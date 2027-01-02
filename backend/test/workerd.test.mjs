import test from "node:test";
import assert from "node:assert/strict";
import {Miniflare,convertV4MiniflareOptions} from "miniflare";
import {fileURLToPath} from "node:url";

const authURL="https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com";
const appURL="https://firebaseappcheck.googleapis.com/v1/jwks";
const providerURL="https://generativelanguage.googleapis.com/v1beta/models/gemini-test:generateContent";
const paidURL="https://generativelanguage.googleapis.com/v1beta/models/gemini-paid-test:generateContent";
const env={AI_MODE:"gemini",TESTER_UIDS:"tester-a,tester-b",FIREBASE_PROJECT_ID:"test-project",
  FIREBASE_PROJECT_NUMBER:"123",FIREBASE_APP_ID:"1:123:android:abc",
  GLOBAL_DAILY_LIMIT:"20",GLOBAL_MINUTE_LIMIT:"2",GEMINI_API_KEY:"fake-test-key",
  GEMINI_MODEL:"gemini-test",NONPERSONAL_TESTS_ONLY:"confirmed"};
const algorithm={name:"RSASSA-PKCS1-v1_5",modulusLength:2048,publicExponent:new Uint8Array([1,0,1]),hash:"SHA-256"};
const base64url=x=>Buffer.from(x).toString("base64url");
async function signer(kid) {
  const {publicKey,privateKey}=await crypto.subtle.generateKey(algorithm,true,["sign","verify"]);
  const jwk={...await crypto.subtle.exportKey("jwk",publicKey),kid};
  return {jwk,token:async(claims,override={})=>{
    const message=base64url(JSON.stringify({alg:"RS256",kid,typ:"JWT",...override}))+"."+base64url(JSON.stringify(claims));
    return message+"."+base64url(await crypto.subtle.sign(algorithm.name,privateKey,new TextEncoder().encode(message)));
  }};
}
async function fixture(t,opts={}) {
  const a=await signer("auth-key"), b=await signer("app-key");
  const now=Math.floor(Date.now()/1000);
  const authClaims={aud:env.FIREBASE_PROJECT_ID,iss:"https://securetoken.google.com/"+env.FIREBASE_PROJECT_ID,
    sub:"tester-a",iat:now-10,auth_time:now-10,exp:now+3600,email_verified:true};
  const appClaims={iss:"https://firebaseappcheck.googleapis.com/123",aud:["projects/123"],sub:env.FIREBASE_APP_ID,exp:now+3600};
  const hits=[];
  const mf=new Miniflare(convertV4MiniflareOptions({
    name:"parkmark-ai",
    modulesRoot:fileURLToPath(new URL("../src/",import.meta.url)),
    modules:["worker","auth","ledger","quota","prompt"].map(name=>({
      type:"ESModule",path:fileURLToPath(new URL("../src/"+name+".mjs",import.meta.url))
    })),
    compatibilityDate:"2026-12-01",bindings:{...env,...(opts.paid?{PAID_TESTING_ENABLED:"confirmed",PAID_TESTER_UIDS:"tester-a",GEMINI_PAID_MODEL:"gemini-paid-test",GEMINI_PAID_API_KEY:"fake-paid-key"}:{})},
    durableObjects:{QUOTA:{className:"QuotaLedger",useSQLite:true}},
    outboundService:async req=>{
      hits.push(req.url);
      if(req.url===authURL) {
        if(opts.authRedirect)return new Response(null,{status:302,headers:{Location:"https://unexpected.example/key"}});
        return Response.json({keys:[a.jwk]},{headers:{"cache-control":"max-age=300"}});
      }
      if(req.url===appURL)return Response.json({keys:[b.jwk]},{headers:{"cache-control":"max-age=300"}});
      if(req.url===providerURL||req.url===paidURL){
        assert.equal(req.headers.get("x-goog-api-key"),req.url===paidURL?"fake-paid-key":"fake-test-key");
        const body=await req.json();
        assert.equal(body.contents[0].role,"user");
        assert.equal(body.contents[0].parts[2].inlineData.mimeType,"image/jpeg");
        assert.deepEqual(body.generationConfig.responseFormat,{text:{mimeType:"APPLICATION_JSON",schema:{
          type:"object",properties:{relevantPhotos:{type:"array",items:{type:"integer"}},notes:{type:"string"}},
          required:["relevantPhotos","notes"]
        }}});
        assert.equal(body.generationConfig.maxOutputTokens,2048);
        assert.equal(body.generationConfig.responseSchema,undefined);
        assert.equal(body.generationConfig.responseMimeType,undefined);
        if(opts.providerBadRequest)return Response.json({error:{status:"INVALID_ARGUMENT",message:"API key not valid. Please pass a valid API key.",details:[{reason:"API_KEY_INVALID"}]}},{status:400});
        assert.match(body.contents[0].parts[0].text,/distinctive permanent landmarks/);
        if(opts.vehicle) {
          assert.match(body.contents[0].parts[0].text,/Toyota/);
          assert.match(body.contents[0].parts[0].text,/Corolla/);
          assert.match(body.contents[0].parts[0].text,/Never assume ownership/);
        }
        if(opts.providerRedirect)return new Response(null,{status:302,headers:{Location:"https://unexpected.example/api"}});
        return Response.json({candidates:[{finishReason:"STOP",content:{parts:[{text:JSON.stringify({relevantPhotos:[1],notes:"Level 3, beside the blue B7 pillar."})}]}}]});
      }
      throw Error("Unexpected outbound request");
    }
  }));
  t.after(()=>mf.dispose());
  const request=async(path,method="GET",authOverride={},appOverride={},missing=false)=>{
    const id=await a.token({...authClaims,...authOverride});
    const app=await b.token({...appClaims,...appOverride});
    const headers={"content-type":"application/json",authorization:"Bearer "+id,"x-firebase-appcheck":app};
    if(missing)delete headers["x-firebase-appcheck"];
    const r=await mf.dispatchFetch("https://worker.test"+path,{method,headers,...(method==="POST"?{body:JSON.stringify({photos:["/9j/2Q=="],...(opts.vehicle?{vehicle:opts.vehicle}:{})})}:{})});
    return {code:r.status,...await r.json()};
  };
  return {request,hits};
}
test("actual Workers runtime: signed Auth + signed App Check + SQLite quota + Gemini response",async t=>{
  const {request,hits}=await fixture(t);
  const before=await request("/v1/allowance");
  assert.equal(before.code,200);assert.equal(before.remaining,3);
  const generated=await request("/v1/notes","POST");
  assert.equal(generated.code,200);assert.equal(generated.mock,false);assert.equal(generated.remaining,2);
  assert.deepEqual(generated.result,{relevantPhotos:[1],notes:"Level 3, beside the blue B7 pillar."});
  assert.equal((await request("/v1/allowance")).remaining,2);
  assert.equal((await request("/v1/notes","POST")).status,"COOLDOWN");
  assert.equal((await request("/v1/allowance","GET",{sub:"tester-b"})).remaining,3);
  assert.equal((await request("/v1/allowance","GET",{email_verified:false})).code,401);
  assert.equal((await request("/v1/allowance","GET",{aud:"wrong-project"})).code,401);
  assert.equal((await request("/v1/allowance","GET",{},{sub:"different-app"})).code,401);
  assert.equal((await request("/v1/allowance","GET",{},{},true)).code,401);
  assert.equal((await request("/v1/allowance","GET",{sub:"not-allowed"})).code,403);
  assert.equal(hits.filter(x=>x===providerURL).length,1);
});
test("actual Workers runtime: public-key redirects fail closed before spending quota",async t=>{
  const {request,hits}=await fixture(t,{authRedirect:true});
  assert.equal((await request("/v1/allowance")).code,401);
  assert.deepEqual(hits,[authURL]);
});
test("actual Workers runtime: provider redirect never forwards key; failed generation returns account credit",async t=>{
  const {request,hits}=await fixture(t,{providerRedirect:true});
  const out=await request("/v1/notes","POST");
  assert.equal(out.code,502); assert.equal(out.status,"UNAVAILABLE");
  assert.equal(out.remaining,3);
  assert.equal((await request("/v1/allowance")).remaining,3);
  assert.equal((await request("/v1/notes","POST")).status,"COOLDOWN");
  assert.equal(hits.includes("https://unexpected.example/api"),false);
});

test("actual Workers runtime: provider 400 refunds account credit without bypassing cooldown",async t=>{
  const {request,hits}=await fixture(t,{providerBadRequest:true});
  const out=await request("/v1/notes","POST");
  assert.equal(out.code,502); assert.equal(out.status,"UNAVAILABLE");
  assert.equal(out.remaining,3);
  assert.equal((await request("/v1/allowance")).remaining,3);
  assert.equal((await request("/v1/notes","POST")).status,"COOLDOWN");
  assert.equal(hits.filter(x=>x===providerURL).length,1);
});

test("actual Workers runtime: selected vehicle is contextualized in same provider request",async t=>{
  const {request,hits}=await fixture(t,{vehicle:{make:"Toyota",model:"Corolla",year:"2022",color:"White"}});
  const out=await request("/v1/notes","POST");
  assert.equal(out.code,200); assert.equal(out.remaining,2);
  assert.equal(hits.filter(x=>x===providerURL).length,1);
});

test("actual Workers runtime: paid route uses separate secret, model and quota",async t=>{
  const {request,hits}=await fixture(t,{paid:true});
  assert.equal((await request("/v1/paid/notes","POST",{sub:"tester-b"})).code,403);
  const paid=await request("/v1/paid/notes","POST");
  assert.equal(paid.code,200); assert.equal(paid.remaining,2);
  assert.equal((await request("/v1/allowance")).remaining,3);
  const free=await request("/v1/notes","POST");
  assert.equal(free.code,200);
  assert.equal(hits.filter(x=>x===providerURL).length,1);
  assert.equal(hits.filter(x=>x===paidURL).length,1);
});
