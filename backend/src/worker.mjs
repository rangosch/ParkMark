import {authenticate} from "./auth.mjs";
import {PROMPT} from "./prompt.mjs";
import {limits} from "./quota.mjs";
export {QuotaLedger} from "./ledger.mjs";
const MAX_BODY=3800000;
const MAX_IMAGE=700000; // base64 characters, ~525 KB JPEG
const reply=(body,status=200)=>Response.json(body,{status,headers:{"Cache-Control":"no-store","X-Content-Type-Options":"nosniff"}});
async function limitedJson(req) {
  if(!req.headers.get("content-type")?.toLowerCase().startsWith("application/json")) throw Error("type");
  if(Number(req.headers.get("content-length"))>MAX_BODY) throw Error("size");
  if(!req.body) throw Error("body");
  const reader=req.body.getReader(); let n=0; const chunks=[];
  try {
    for(;;) {
      const {value,done}=await reader.read(); if(done) break;
      n+=value.length; if(n>MAX_BODY) throw Error("size"); chunks.push(value);
    }
  } catch(e){await reader.cancel().catch(()=>{});throw e;}
  const all=new Uint8Array(n); let at=0; for(const chunk of chunks){all.set(chunk,at);at+=chunk.length;}
  return JSON.parse(new TextDecoder("utf-8",{fatal:true}).decode(all));
}
export function validatePhotos(body) {
  if (!body||Object.keys(body).length!==1||!Array.isArray(body.photos)||body.photos.length<1||body.photos.length>5) throw Error("photos");
  for(const image of body.photos) {
    if(typeof image!=="string"||image.length>MAX_IMAGE||image.length%4!==0||!image.startsWith("/9j/")||!/^[A-Za-z0-9+/]+={0,2}$/.test(image)) throw Error("jpeg");
    const bytes=atob(image); if(!bytes.endsWith("\xff\xd9")) throw Error("jpeg end");
  }
  return body.photos;
}
export function normalize(raw,total) {
  if(!raw||typeof raw.notes!=="string"||!Array.isArray(raw.relevantPhotos)) throw Error("response");
  const seen=new Set();
  for(const i of raw.relevantPhotos) {
    if(!Number.isInteger(i)||i<1||i>total||seen.has(i)) throw Error("index");
    seen.add(i);
  }
  const notes=raw.notes.trim().replace(/\s+/g," ");
  if(notes.length>250) throw Error("length");
  return {relevantPhotos:[...seen],notes:seen.size?notes:""};
}
async function gemini(env,photos) {
  const parts=[{text:PROMPT}];
  photos.forEach((p,i)=>parts.push({text:"Photo "+(i+1)},{inlineData:{mimeType:"image/jpeg",data:p}}));
  const response=await fetch("https://generativelanguage.googleapis.com/v1beta/models/"+encodeURIComponent(env.GEMINI_MODEL)+":generateContent",{
    // Fail closed on 3xx without forwarding the Gemini API key.
    method:"POST",redirect:"manual",signal:AbortSignal.timeout(45000),
    headers:{"Content-Type":"application/json","x-goog-api-key":env.GEMINI_API_KEY},
    body:JSON.stringify({contents:[{parts}],generationConfig:{responseMimeType:"application/json",responseSchema:{type:"OBJECT",properties:{relevantPhotos:{type:"ARRAY",items:{type:"INTEGER"}},notes:{type:"STRING"}},required:["relevantPhotos","notes"]},maxOutputTokens:512}})
  });
  if(response.status===429)return {rateLimited:true};
  if(!response.ok){
    let reason="UNKNOWN";
    try {
      const error=await response.json();
      if(typeof error.error?.status==="string"&&/^[A-Z_]{1,40}$/.test(error.error.status))reason=error.error.status;
    } catch {}
    console.warn("PARKMARK_PROVIDER","http",response.status,reason);
    throw Error("provider");
  }
  const data=await response.json();
  const candidate=data.candidates?.[0];
  if(!candidate||candidate.finishReason!=="STOP"){console.warn("PARKMARK_PROVIDER","incomplete",["MAX_TOKENS","SAFETY","RECITATION","OTHER"].includes(candidate?.finishReason)?candidate.finishReason:"UNKNOWN");throw Error("incomplete");}
  const content=candidate.content?.parts?.filter(p=>!p.thought&&typeof p.text==="string").map(p=>p.text).join("");
  try {return {result:normalize(JSON.parse(content),photos.length)};}
  catch {console.warn("PARKMARK_PROVIDER","invalid structured response");throw Error("response");}
}
function enabled(env) {
  if(!["mock","gemini"].includes(env.AI_MODE)) return false;
  if(!env.TESTER_UIDS?.trim()) return false;
  if(env.AI_MODE==="gemini"&&(!env.GEMINI_API_KEY||env.NONPERSONAL_TESTS_ONLY!=="confirmed"||!/^gemini-[a-z0-9.-]+$/.test(env.GEMINI_MODEL)))return false;
  limits(env); return true;
}
export function createHandler({auth=authenticate,generate=gemini}={}) {
  return async (req,env)=>{
    try {
      const path=new URL(req.url).pathname;
      if(path==="/health"&&req.method==="GET")return reply({status:"OK",mode:env.AI_MODE==="disabled"?"disabled":"configured",revision:"quota-refund-v3"});
      if(!((path==="/v1/allowance"&&req.method==="GET")||(path==="/v1/notes"&&req.method==="POST")))return reply({status:"NOT_FOUND"},404);
      if(!enabled(env))return reply({status:"DISABLED"},503);
      let uid;
      try{uid=await auth(req,env);}catch{return reply({status:"UNAUTHORIZED"},401);}
      if(!env.TESTER_UIDS.split(",").map(x=>x.trim()).includes(uid))return reply({status:"DISABLED"},403);
      const hashed=Array.from(new Uint8Array(await crypto.subtle.digest("SHA-256",new TextEncoder().encode(uid))),n=>n.toString(16).padStart(2,"0")).join("");
      const stub=env.QUOTA.get(env.QUOTA.idFromName("project-ledger-v1"));
      const ledger=async (action,reservationAt)=>{
        const r=await stub.fetch("https://ledger.internal/"+action,{method:"POST",headers:{"Content-Type":"application/json"},body:JSON.stringify({uid:hashed,reservationAt})});
        if(!r.ok)throw Error("ledger");
        return r.json();
      };
      if(path==="/v1/allowance")return reply(await ledger("status"));
      let photos;
      try{photos=validatePhotos(await limitedJson(req));}catch{return reply({status:"INVALID_PHOTOS"},400);}
      const {reservationAt,...d}=await ledger("reserve");
      if(d.status!=="OK")return reply(d,429);
      // The reservation is already durably committed before any provider request.
      if(env.AI_MODE==="mock")return reply({...d,mock:true,result:{relevantPhotos:[],notes:""}});
      try {
        const g=await generate(env,photos);
        if(g.rateLimited){
          await ledger("pause");
          const refunded=await ledger("refund",reservationAt);
          return reply({...refunded,status:"CLOUD_LIMIT",retryAt:Date.now()+900000},429);
        }
        return reply({...d,mock:false,result:g.result});
      } catch {
        console.warn("PARKMARK_PROVIDER","generation unsuccessful");
        const refunded=await ledger("refund",reservationAt);
        return reply({...refunded,status:"UNAVAILABLE"},502);
      }
    }catch{return reply({status:"UNAVAILABLE"},503);}
  };
}
export default {fetch:createHandler()};
