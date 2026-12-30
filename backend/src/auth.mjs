const AUTH_KEYS = "https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com";
const APP_KEYS = "https://firebaseappcheck.googleapis.com/v1/jwks";
const cache = new Map();
const decode = s => {
  const base64 = s.replace(/-/g, "+").replace(/_/g, "/");
  return Uint8Array.from(atob(base64.padEnd(Math.ceil(base64.length / 4)*4, "=")), c => c.charCodeAt(0));
};
const json = s => JSON.parse(new TextDecoder().decode(decode(s)));
export async function verifyJwt(token, loadKey, now = Math.floor(Date.now()/1000)) {
  if (typeof token !== "string" || token.length > 12000 || !/^[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+$/.test(token)) throw Error("token");
  const [h,p,s] = token.split(".");
  const header = json(h), claims = json(p);
  if (header.alg !== "RS256" || typeof header.kid !== "string" || !header.kid || header.crit || header.jku || header.jwk || header.x5u) throw Error("header");
  const key = await loadKey(header.kid);
  if (!await crypto.subtle.verify("RSASSA-PKCS1-v1_5", key, decode(s), new TextEncoder().encode(h+"."+p))) throw Error("signature");
  if (!Number.isSafeInteger(claims.exp) || claims.exp <= now) throw Error("expiry");
  if (claims.nbf !== undefined && (!Number.isSafeInteger(claims.nbf) || claims.nbf > now)) throw Error("nbf");
  return {header,claims};
}
async function keyFor(url,kid) {
  let entry = cache.get(url);
  // Unknown kids do not force unbounded fetches; rotation is checked at most once per minute.
  if (!entry || Date.now() >= entry.expires || (!entry.keys.has(kid) && Date.now()-entry.fetched > 60000)) {
    // Workers compatibility dates before 2026-12-22 reject redirect:"error"
    // before any network request. "manual" + !ok fails closed on redirects.
    const response = await fetch(url, {redirect:"manual", signal:AbortSignal.timeout(5000)});
    if (!response.ok) throw Error("keys");
    const data = await response.json();
    const keys = new Map();
    for (const jwk of data.keys ?? []) {
      if (jwk.kty === "RSA" && typeof jwk.kid === "string" && (!jwk.alg || jwk.alg==="RS256") && (!jwk.use || jwk.use==="sig")) {
        keys.set(jwk.kid, await crypto.subtle.importKey("jwk", jwk, {name:"RSASSA-PKCS1-v1_5",hash:"SHA-256"}, false, ["verify"]));
      }
    }
    const seconds = Number(response.headers.get("cache-control")?.match(/max-age=(\d+)/)?.[1] ?? 300);
    entry = {keys, fetched:Date.now(), expires:Date.now()+Math.min(21600,seconds)*1000};
    cache.set(url,entry);
  }
  const key=entry.keys.get(kid);
  if (!key) throw Error("kid");
  return key;
}
export function authClaims(c, project, now) {
  if (c.aud !== project || c.iss !== "https://securetoken.google.com/"+project ||
      typeof c.sub !== "string" || !c.sub || c.sub.length>128 ||
      !Number.isSafeInteger(c.iat) || c.iat>now ||
      !Number.isSafeInteger(c.auth_time) || c.auth_time>now ||
      c.email_verified !== true) throw Error("auth claims");
  return c.sub;
}
export function appClaims(h,c,number,appId) {
  if (h.typ !== "JWT" || c.iss !== "https://firebaseappcheck.googleapis.com/"+number ||
      !Array.isArray(c.aud) || !c.aud.includes("projects/"+number) || c.sub !== appId) throw Error("app claims");
}
export async function authenticate(request,env) {
  const bearer=request.headers.get("authorization")?.match(/^Bearer ([^ ]+)$/i)?.[1];
  const number=env.FIREBASE_PROJECT_NUMBER;
  if (!env.FIREBASE_PROJECT_ID || !/^\d+$/.test(number) || !env.FIREBASE_APP_ID) throw Error("configuration");
  const now=Math.floor(Date.now()/1000);
  // Do not log tokens, claims, key IDs, URLs with parameters or error messages.
  // Stage labels are deliberately constant and are safe to inspect in a live tail.
  const stage = async (name, action) => {
    try { return await action(); }
    catch (err) {
      const reason = ["token","header","signature","expiry","nbf","kid",
        "auth claims","app claims","keys"].includes(err?.message)
        ? err.message : "runtime";
      console.warn("PARKMARK_AUTH", name, reason);
      throw Error(name);
    }
  };
  const {claims}=await stage("firebase-auth-signature",()=>verifyJwt(bearer,kid=>keyFor(AUTH_KEYS,kid),now));
  const uid=await stage("firebase-auth-claims",()=>authClaims(claims,env.FIREBASE_PROJECT_ID,now));
  const app=await stage("app-check-signature",()=>verifyJwt(request.headers.get("x-firebase-appcheck"),kid=>keyFor(APP_KEYS,kid),now));
  await stage("app-check-claims",()=>appClaims(app.header,app.claims,number,env.FIREBASE_APP_ID));
  return uid;
}
