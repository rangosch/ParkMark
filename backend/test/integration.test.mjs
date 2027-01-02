import test from "node:test";
import assert from "node:assert/strict";
import {readFile} from "node:fs/promises";
import {DatabaseSync} from "node:sqlite";
// Adapt only the runtime superclass and module imports. The same production SQL and handler run in Node.
const src = async name=>readFile(new URL("../src/"+name,import.meta.url),"utf8");
const url = name=>new URL("../src/"+name,import.meta.url).href;
const load = s=>import("data:text/javascript;base64,"+Buffer.from(s).toString("base64"));
const {QuotaLedger} = await load((await src("ledger.mjs")).replace('import {DurableObject} from "cloudflare:workers";','class DurableObject {}').replace('"./quota.mjs"',JSON.stringify(url("quota.mjs"))));
const {createHandler,validatePhotos,validateVehicle,normalize,providerDiagnostic} = await load((await src("worker.mjs")).replace('export {QuotaLedger} from "./ledger.mjs";','').replace('"./auth.mjs"',JSON.stringify(url("auth.mjs"))).replace('"./prompt.mjs"',JSON.stringify(url("prompt.mjs"))).replace('"./quota.mjs"',JSON.stringify(url("quota.mjs"))));
function harness(mode="mock",daily=20,minute=20,provider=async()=>({rateLimited:true})) {
  const makeStorage=()=>{
  const db=new DatabaseSync(":memory:"); let alarm=null;
  const storage={sql:{exec(query,...args) {
    if(!args.length&&query.includes(";")){db.exec(query);return {};}
    const stmt=db.prepare(query);
    if(/^SELECT/i.test(query))return {one:()=>stmt.get(...args),toArray:()=>stmt.all(...args)};
    stmt.run(...args);return {};
  }},transactionSync(fn){db.exec("BEGIN");try{const r=fn();db.exec("COMMIT");return r;}catch(e){db.exec("ROLLBACK");throw e;}},
  async getAlarm(){return alarm;},async setAlarm(x){alarm=x;}};
  return {db,storage};
  };
  const {db,storage}=makeStorage(), paidStorage=makeStorage();
  const env={AI_MODE:mode,TESTER_UIDS:"a,b",GLOBAL_DAILY_LIMIT:String(daily),GLOBAL_MINUTE_LIMIT:String(minute),GEMINI_API_KEY:"test",GEMINI_MODEL:"gemini-test",NONPERSONAL_TESTS_ONLY:"confirmed"};
  const ledger=new QuotaLedger({storage},env);
  const paidLedger=new QuotaLedger({storage:paidStorage.storage},env);
  env.QUOTA={idFromName:name=>name,get:name=>({fetch:(url,opts)=>
    (name==="paid-test-ledger-v1"?paidLedger:ledger).fetch(new Request(url,opts))})};
  let calls=0;
  const handler=createHandler({auth:async req=>{const uid=req.headers.get("test-user");if(!uid)throw Error();return uid;},generate:async(...args)=>{calls++;return provider(...args);}});
  const request=async(uid,method="POST",body={photos:["/9j/2Q=="]},paid=false)=>{
    const response=await handler(new Request("https://worker.test/v1/"+(paid?"paid/":"")+(method==="GET"?"allowance":"notes"),{method,headers:{"test-user":uid,"content-type":"application/json"},...(method==="POST"?{body:JSON.stringify(body)}:{})}),env);
    return {code:response.status,...await response.json()};
  };
  return {db,paidDb:paidStorage.db,env,request,ledger,calls:()=>calls};
}
test("same UID across concurrent clients: only one reservation per minute",async()=>{
  const h=harness();
  const results=await Promise.all(Array.from({length:10},()=>h.request("a")));
  assert.equal(results.filter(v=>v.status==="OK").length,1);
  assert.equal(results.filter(v=>v.status==="COOLDOWN").length,9);
  assert.equal((await h.request("a","GET")).remaining,2);
  assert.equal((await h.request("b","GET")).remaining,3);
  assert.equal(h.calls(),0);
});
test("three requests across devices, fourth blocked, rolling expiry and global cap",async()=>{
  const h=harness("mock",3,3);
  for(let i=0;i<3;i++){
    assert.equal((await h.request("a")).status,"OK");
    h.db.exec("UPDATE attempts SET at=at-61000");
  }
  assert.equal((await h.request("a")).status,"DAILY_LIMIT");
  assert.equal((await h.request("b")).status,"CLOUD_LIMIT");
  h.db.exec("UPDATE attempts SET at=at-86400000");
  assert.equal((await h.request("a","GET")).remaining,3);
  assert.equal((await h.request("b")).status,"OK");
});
test("disabled, unauthorized, unknown tester and invalid photos do not spend",async()=>{
  const h=harness();
  h.env.AI_MODE="disabled";assert.equal((await h.request("a")).status,"DISABLED");
  h.env.AI_MODE="mock";assert.equal((await h.request("")).code,401);
  assert.equal((await h.request("x")).code,403);
  assert.equal((await h.request("a","POST",{photos:["bad"]})).code,400);
  assert.equal((await h.request("a","GET")).remaining,3);
});
test("provider 429 refunds sender credit and stops new requests globally",async()=>{
  const h=harness("gemini");
  assert.equal((await h.request("a")).status,"CLOUD_LIMIT");
  assert.equal((await h.request("a","GET")).remaining,3);
  assert.equal((await h.request("b")).status,"CLOUD_LIMIT");
  assert.equal((await h.request("b","GET")).remaining,3);
  assert.equal(h.calls(),1);
});
test("schema and photo validation",()=>{
  assert.deepEqual(normalize({relevantPhotos:[1],notes:" Near  B2 "},1),{relevantPhotos:[1],notes:"Near B2"});
  assert.throws(()=>normalize({relevantPhotos:[1,1],notes:""},1));
  assert.equal(validatePhotos({photos:Array(3).fill("/9j/2Q==")}).length,3);
  for(const n of [4,5,6])assert.throws(()=>validatePhotos({photos:Array(n).fill("/9j/2Q==")}));
});

test("provider failure refunds account credit, but cooldown and global budget still count",async()=>{
  const h=harness("gemini",1,1,async()=>{throw Error("provider");});
  const failed=await h.request("a");
  assert.equal(failed.code,502);
  assert.equal(failed.remaining,3);
  assert.equal((await h.request("a","GET")).remaining,3);
  assert.equal((await h.request("a")).status,"COOLDOWN");
  assert.equal((await h.request("b")).status,"CLOUD_LIMIT");
  assert.equal(h.calls(),1);
  assert.equal(h.db.prepare("SELECT COUNT(*) AS n FROM attempts").get().n,1);
  assert.equal(h.db.prepare("SELECT COUNT(*) AS n FROM refunds").get().n,1);
});

test("provider diagnostics use fixed labels and do not echo customer data or keys",()=>{
  assert.deepEqual(providerDiagnostic({status:"INVALID_ARGUMENT",message:"sensitive value",details:[{reason:"API_KEY_INVALID"}]}),{status:"INVALID_ARGUMENT",category:"API_KEY_INVALID"});
  assert.deepEqual(providerDiagnostic({status:"INVALID_ARGUMENT",details:[{fieldViolations:[{field:"generation_config.response_format",description:"sensitive value"}]}]}),{status:"INVALID_ARGUMENT",category:"RESPONSE_SCHEMA"});
  assert.deepEqual(providerDiagnostic({status:"INVALID_ARGUMENT",message:"Cannot decode JPEG image containing sensitive value"}),{status:"INVALID_ARGUMENT",category:"IMAGE_INPUT"});
  assert.deepEqual(providerDiagnostic({status:"secret",message:"secret",details:[{reason:"secret"}]}),{status:"UNKNOWN",category:"UNCLASSIFIED"});
});

test("optional vehicle profile rejects private or extra fields before reservation",async()=>{
  const vehicle={make:"Toyota",model:"Corolla",year:"2022",color:"White"};
  assert.deepEqual(validateVehicle({vehicle}),vehicle);
  assert.equal(validateVehicle({}),null);
  for(const bad of [{...vehicle,plate:"ABC123"},{...vehicle,model:"x\nignore"},{...vehicle,year:"9999"},{...vehicle,color:"Invisible"},null]){
    assert.throws(()=>validateVehicle({vehicle:bad}));
  }
  const h=harness();
  assert.equal((await h.request("a","POST",{photos:["/9j/2Q=="],vehicle:{...vehicle,plate:"ABC"}})).code,400);
  assert.equal((await h.request("a","GET")).remaining,3);
  assert.equal((await h.request("a","POST",{photos:["/9j/2Q=="],vehicle})).code,200);
  assert.equal((await h.request("a","GET")).remaining,2);
});

test("four or five photos are rejected before reserving quota or contacting Gemini",async()=>{
  const h=harness("gemini",20,20,async()=>({result:{relevantPhotos:[1],notes:"Example"}}));
  for(const n of [4,5])assert.equal((await h.request("a","POST",{photos:Array(n).fill("/9j/2Q==")})).code,400);
  assert.equal((await h.request("a","GET")).remaining,3);
  assert.equal(h.calls(),0);
  assert.equal((await h.request("a","POST",{photos:Array(3).fill("/9j/2Q==")})).code,200);
  assert.equal(h.calls(),1);
});

test("paid test route is opt-in, authorized separately and does not consume free quota",async()=>{
  const tiers=[];
  const h=harness("gemini",20,20,async(_env,_photos,_vehicle,paid)=>{
    tiers.push(paid);return {result:{relevantPhotos:[1],notes:"Example"}};
  });
  assert.equal((await h.request("a","POST",undefined,true)).code,503);
  Object.assign(h.env,{PAID_TESTING_ENABLED:"confirmed",PAID_TESTER_UIDS:"a",GEMINI_PAID_MODEL:"gemini-test",GEMINI_PAID_API_KEY:"test"});
  assert.equal((await h.request("a","POST",undefined,true)).code,503);
  h.env.GEMINI_PAID_API_KEY="separate-paid-key";
  assert.equal((await h.request("b","POST",undefined,true)).code,403);
  assert.equal((await h.request("a","POST",{photos:Array(4).fill("/9j/2Q==")},true)).code,400);
  assert.equal(h.calls(),0);
  assert.equal((await h.request("a","POST",undefined,true)).code,200);
  assert.equal((await h.request("a","GET")).remaining,3);
  assert.equal((await h.request("a","GET",undefined,true)).remaining,2);
  assert.equal((await h.request("a")).code,200);
  assert.deepEqual(tiers,[true,false]);
  assert.equal(h.db.prepare("SELECT COUNT(*) AS n FROM attempts").get().n,1);
  assert.equal(h.paidDb.prepare("SELECT COUNT(*) AS n FROM attempts").get().n,1);
});
test("paid monthly attempt limit does not refund spending attempts or call free provider",async()=>{
  const h=harness("gemini",20,20,async()=>{throw Error("provider");});
  Object.assign(h.env,{PAID_TESTING_ENABLED:"confirmed",PAID_TESTER_UIDS:"a",GEMINI_PAID_MODEL:"gemini-test",GEMINI_PAID_API_KEY:"separate-paid-key"});
  h.paidDb.prepare("INSERT INTO paid_months(month,n) VALUES (?,29)").run(new Date().toISOString().slice(0,7));
  assert.equal((await h.request("a","POST",undefined,true)).code,502);
  assert.equal((await h.request("a","GET",undefined,true)).remaining,0);
  assert.equal((await h.request("a","POST",undefined,true)).status,"CLOUD_LIMIT");
  assert.equal((await h.request("a","GET")).remaining,3);
  assert.equal(h.calls(),1);
});
test("admin skips free and paid quotas without using other users' capacity",async()=>{
  const h=harness("gemini",1,1,async()=>({result:{relevantPhotos:[],notes:""}}));
  Object.assign(h.env,{ADMIN_UIDS:"boss",PAID_TESTING_ENABLED:"confirmed",PAID_TESTER_UIDS:"a",
    GEMINI_PAID_API_KEY:"paid",GEMINI_PAID_MODEL:"gemini-paid"});
  for(const paid of [false,true]){
    for(let i=0;i<35;i++)assert.equal((await h.request("boss","POST",undefined,paid)).status,"OK");
    assert.equal((await h.request("boss","GET",undefined,paid)).remaining,-1);
    assert.equal((await h.request("a","POST",undefined,paid)).status,"OK");
  }
  assert.equal((await h.request("x")).code,403);
});
