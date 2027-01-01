import {DurableObject} from "cloudflare:workers";
import {DAY,MINUTE,decide,limits} from "./quota.mjs";
export class QuotaLedger extends DurableObject {
  constructor(ctx,env) {
    super(ctx,env);
    this.storage=ctx.storage; this.sql=ctx.storage.sql; this.env=env;
    this.sql.exec("CREATE TABLE IF NOT EXISTS attempts (id INTEGER PRIMARY KEY, uid TEXT NOT NULL, at INTEGER NOT NULL); CREATE INDEX IF NOT EXISTS attempts_at ON attempts(at); CREATE INDEX IF NOT EXISTS attempts_uid_at ON attempts(uid,at); CREATE TABLE IF NOT EXISTS state (k TEXT PRIMARY KEY, v INTEGER NOT NULL); CREATE TABLE IF NOT EXISTS refunds (uid TEXT NOT NULL, at INTEGER NOT NULL, PRIMARY KEY(uid,at))");
  }
  async alarm() {
    this.sql.exec("DELETE FROM attempts WHERE at <= ?",Date.now()-DAY);
    this.sql.exec("DELETE FROM refunds WHERE at <= ?",Date.now()-DAY);
    this.sql.exec("DELETE FROM state WHERE v <= ?",Date.now());
    const row=this.sql.exec("SELECT MIN(at) AS oldest FROM attempts").one();
    if (row.oldest!==null) await this.storage.setAlarm(Math.max(Date.now()+1000,row.oldest+DAY));
  }
  async fetch(req) {
    const action=new URL(req.url).pathname;
    if(req.method!=="POST") return new Response(null,{status:405});
    const {uid,reservationAt}=await req.json();
    if(typeof uid!=="string"||!/^[a-f0-9]{64}$/.test(uid)) return new Response(null,{status:400});
    const now=Date.now(), cfg=limits(this.env);
    const result=this.storage.transactionSync(()=>{
      this.sql.exec("DELETE FROM attempts WHERE at <= ?",now-DAY);
      this.sql.exec("DELETE FROM refunds WHERE at <= ?",now-DAY);
      if(action==="/pause") {
        this.sql.exec("INSERT INTO state (k,v) VALUES ('pause',?) ON CONFLICT(k) DO UPDATE SET v=max(v,excluded.v)",now+15*MINUTE);
        return {status:"OK"};
      }
      if(action==="/refund") {
        if(!Number.isSafeInteger(reservationAt)||reservationAt>now) throw Error("bad reservation");
        this.sql.exec("INSERT OR IGNORE INTO refunds(uid,at) SELECT uid,at FROM attempts WHERE uid=? AND at=?",uid,reservationAt);
      } else if(action!=="/reserve"&&action!=="/status") throw Error("bad action");
      const account=this.sql.exec("SELECT COUNT(*) AS n, MIN(at) AS oldest FROM attempts WHERE uid=? AND NOT EXISTS (SELECT 1 FROM refunds WHERE refunds.uid=attempts.uid AND refunds.at=attempts.at)",uid).one();
      account.latest=this.sql.exec("SELECT MAX(at) AS latest FROM attempts WHERE uid=?",uid).one().latest;
      const global=this.sql.exec("SELECT COUNT(*) AS n, MIN(at) AS oldest FROM attempts").one();
      const minute=this.sql.exec("SELECT COUNT(*) AS n, MIN(at) AS oldest FROM attempts WHERE at>?",now-MINUTE).one();
      const pause=this.sql.exec("SELECT v FROM state WHERE k='pause'").toArray()[0]?.v??0;
      const d=decide(account,global,minute,pause,now,cfg,action==="/reserve");
      if(action==="/reserve"&&d.status==="OK") {
        this.sql.exec("INSERT INTO attempts(uid,at) VALUES (?,?)",uid,now);
        return {...d,reservationAt:now};
      }
      return d;
    });
    if(action==="/reserve"&&result.status==="OK"&&await this.storage.getAlarm()===null) await this.storage.setAlarm(now+DAY);
    return Response.json(result);
  }
}
