export const DAY = 86400000;
export const MINUTE = 60000;
export const ACCOUNT_LIMIT = 3;
export function limits(env) {
  const daily=Number(env.GLOBAL_DAILY_LIMIT), minute=Number(env.GLOBAL_MINUTE_LIMIT);
  if (!Number.isSafeInteger(daily)||daily<1||daily>10000||!Number.isSafeInteger(minute)||minute<1||minute>daily) throw Error("Invalid limits");
  return {daily,minute};
}
export function decide(account,global,globalMinute,pause,now,cfg,reserve) {
  const remaining=Math.max(0,ACCOUNT_LIMIT-account.n);
  const base={remaining,limit:ACCOUNT_LIMIT,resetAt:account.oldest===null?0:account.oldest+DAY};
  if (!reserve) return {status:"OK",...base};
  if (!remaining) return {status:"DAILY_LIMIT",...base,retryAt:base.resetAt};
  if (account.latest!==null && account.latest+MINUTE>now) return {status:"COOLDOWN",...base,retryAt:account.latest+MINUTE};
  if (pause>now) return {status:"CLOUD_LIMIT",...base,retryAt:pause};
  if (global.n>=cfg.daily) return {status:"CLOUD_LIMIT",...base,retryAt:global.oldest+DAY};
  if (globalMinute.n>=cfg.minute) return {status:"CLOUD_LIMIT",...base,retryAt:globalMinute.oldest+MINUTE};
  return {status:"OK",remaining:remaining-1,limit:ACCOUNT_LIMIT,resetAt:base.resetAt||now+DAY};
}
