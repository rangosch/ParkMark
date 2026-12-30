import test from "node:test";
import assert from "node:assert/strict";
import {decide,DAY,MINUTE,limits} from "../src/quota.mjs";
import {authClaims,appClaims,verifyJwt} from "../src/auth.mjs";
const now=2*DAY,cfg={daily:20,minute:2},empty={n:0,oldest:null,latest:null};
const run=(a=empty,g=empty,m=empty,p=0,r=true)=>decide(a,g,m,p,now,cfg,r);
test("three rolling daily requests, no midnight reset",()=>{
  assert.equal(run().remaining,2);
  assert.equal(run({n:2,oldest:now-2*MINUTE,latest:now-MINUTE}).remaining,0);
  assert.equal(run({n:3,oldest:now-3*MINUTE,latest:now-MINUTE}).status,"DAILY_LIMIT");
  assert.equal(run({n:2,oldest:now-2*MINUTE,latest:now-MINUTE}).status,"OK");
});
test("cooldown, global daily/minute, provider pause, reading doesn't consume",()=>{
  assert.equal(run({n:1,oldest:now-1,latest:now-1}).status,"COOLDOWN");
  assert.equal(run(empty,{n:20,oldest:now-100}).status,"CLOUD_LIMIT");
  assert.equal(run(empty,empty,{n:2,oldest:now-100}).status,"CLOUD_LIMIT");
  assert.equal(run(empty,empty,empty,now+10).status,"CLOUD_LIMIT");
  assert.equal(run(empty,empty,empty,0,false).remaining,3);
  assert.throws(()=>limits({GLOBAL_DAILY_LIMIT:"0",GLOBAL_MINUTE_LIMIT:"1"}));
});
test("Firebase claim validation rejects wrong project, unverified and future auth",()=>{
  const t=1000,c={aud:"park",iss:"https://securetoken.google.com/park",sub:"uid",iat:900,auth_time:900,email_verified:true};
  assert.equal(authClaims(c,"park",t),"uid");
  for(const x of [{aud:"else"},{iss:"else"},{email_verified:false},{auth_time:1001},{sub:""}]){
    assert.throws(()=>authClaims({...c,...x},"park",t));
  }
  appClaims({typ:"JWT"},{iss:"https://firebaseappcheck.googleapis.com/123",aud:["projects/123"],sub:"app"},"123","app");
  assert.throws(()=>appClaims({typ:"JWT"},{iss:"https://firebaseappcheck.googleapis.com/123",aud:["projects/123"],sub:"other"},"123","app"));
});
test("JWT signature, wrong signature, expired and alg none",async()=>{
  const keys=await crypto.subtle.generateKey({name:"RSASSA-PKCS1-v1_5",modulusLength:2048,publicExponent:new Uint8Array([1,0,1]),hash:"SHA-256"},true,["sign","verify"]);
  const b64=x=>Buffer.from(x).toString("base64url");
  const make=async(h,p)=>{const data=b64(JSON.stringify(h))+"."+b64(JSON.stringify(p));return data+"."+b64(await crypto.subtle.sign("RSASSA-PKCS1-v1_5",keys.privateKey,new TextEncoder().encode(data)));};
  const h={alg:"RS256",kid:"test"}, token=await make(h,{exp:1001});
  assert.equal((await verifyJwt(token,()=>keys.publicKey,1000)).claims.exp,1001);
  await assert.rejects(verifyJwt(token,()=>keys.publicKey,1001));
  await assert.rejects(verifyJwt(token.split(".").slice(0,2).join(".")+".AAAA",()=>keys.publicKey,1000));
  await assert.rejects(verifyJwt(await make({...h,alg:"none"},{exp:1001}),()=>keys.publicKey,1000));
});
