import { DurableObject } from "cloudflare:workers";
import { createRemoteJWKSet, jwtVerify } from "jose";

interface RateLimitBinding {
  limit(options: { key: string }): Promise<{ success: boolean }>;
}

interface Env {
  DB: D1Database;
  LIVE_ROOMS: DurableObjectNamespace<LiveRoom>;
  GOOGLE_CLIENT_ID: string;
  OWNER_GOOGLE_SUB?: string;
  ALLOWED_ORIGIN?: string;
  RUNTIME_ENV?: string;
  AUTH_CHALLENGE_LIMITER?: RateLimitBinding;
  AUTH_LOGIN_LIMITER?: RateLimitBinding;
  USER_API_LIMITER?: RateLimitBinding;
  FCM_SERVICE_ACCOUNT_JSON?: string;
}

interface AuthUser {
  id: string;
  email: string;
  display_name: string;
  picture_url: string;
  role: "CUSTOMER" | "OWNER";
  created_at: number;
  last_login_at: number;
}

interface AuthChallengeRow {
  id: string;
  nonce_hash: string;
  expires_at: number;
  consumed_at: number | null;
}

interface DeviceRow {
  id: string;
  owner_user_id: string;
  name: string;
}

interface ShareRow {
  id: string;
  device_id: string;
  owner_user_id: string;
  recipient_user_id: string;
  can_live: number;
  can_history: number;
  status: string;
}

interface LocationInput {
  id: string;
  latitude: number;
  longitude: number;
  accuracyMeters?: number | null;
  speedMetersPerSecond?: number | null;
  altitudeMeters?: number | null;
  accelerationMetersPerSecondSquared?: number | null;
  motionState?: string | null;
  capturedAt: number;
}

interface GeofenceRow {
  id: string;
  device_id: string;
  owner_user_id: string;
  name: string;
  latitude: number;
  longitude: number;
  radius_meters: number;
}

interface GeofenceStateRow {
  is_inside: number;
  last_captured_at: number;
  last_location_id: string;
}

const GOOGLE_JWKS = createRemoteJWKSet(
  new URL("https://www.googleapis.com/oauth2/v3/certs")
);

const MAX_BATCH_SIZE = 100;
const MAX_HISTORY_PAGE = 500;

function response(
  request: Request,
  env: Env,
  data: unknown,
  status = 200
): Response {
  const origin = request.headers.get("origin");
  const headers: Record<string, string> = {
    "content-type": "application/json; charset=utf-8",
    "cache-control": "no-store",
    "x-content-type-options": "nosniff",
    "x-frame-options": "DENY",
    "referrer-policy": "no-referrer",
    "content-security-policy": "default-src 'none'; frame-ancestors 'none'",
    "permissions-policy": "camera=(), microphone=(), geolocation=()",
    "strict-transport-security": "max-age=31536000",
    "vary": "Origin"
  };
  if (origin && env.ALLOWED_ORIGIN && origin === env.ALLOWED_ORIGIN) {
    headers["access-control-allow-origin"] = origin;
    headers["access-control-allow-headers"] = "authorization, content-type";
    headers["access-control-allow-methods"] = "GET, POST, DELETE, OPTIONS";
    headers["access-control-max-age"] = "600";
  }
  return new Response(JSON.stringify(data), { status, headers });
}

function failure(request: Request, env: Env, message: string, status = 400) {
  return response(request, env, { error: message }, status);
}

function base64UrlEncode(bytes: Uint8Array): string {
  let binary = "";
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary).replace(/=/g, "").split("+").join("-").split("/").join("_");
}

function fcmBase64Url(value: string | Uint8Array): string {
  const bytes = typeof value === "string" ? new TextEncoder().encode(value) : value;
  let binary = "";
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary).replaceAll("+", "-").replaceAll("/", "_").replace(/=+$/g, "");
}

function fcmPrivateKeyBytes(pemValue: string): Uint8Array {
  const encoded = pemValue
    .replace("-----BEGIN PRIVATE KEY-----", "")
    .replace("-----END PRIVATE KEY-----", "")
    .replace(/\s/g, "");
  const binary = atob(encoded);
  const bytes = new Uint8Array(binary.length);
  for (let index = 0; index < binary.length; index += 1) bytes[index] = binary.charCodeAt(index);
  return bytes;
}

async function sendFcmTopicUpdate(
  env: Env,
  topic: string,
  appName: string,
  version: string
): Promise<string> {
  if (!env.FCM_SERVICE_ACCOUNT_JSON) {
    throw new Error("Cloudflare chưa được cấu hình khóa Firebase Cloud Messaging.");
  }
  let serviceAccount: {
    project_id?: string;
    client_email?: string;
    private_key?: string;
  };
  try {
    serviceAccount = JSON.parse(env.FCM_SERVICE_ACCOUNT_JSON);
  } catch {
    throw new Error("Khóa Firebase trên Cloudflare không phải JSON hợp lệ.");
  }
  const projectId = String(serviceAccount.project_id || "");
  const clientEmail = String(serviceAccount.client_email || "");
  const privateKeyPem = String(serviceAccount.private_key || "");
  if (!/^[a-z0-9-]+$/.test(projectId) || !clientEmail.includes("@") || !privateKeyPem.includes("PRIVATE KEY")) {
    throw new Error("Khóa Firebase trên Cloudflare còn thiếu thông tin tài khoản dịch vụ.");
  }

  const now = Math.floor(Date.now() / 1000);
  const jwtHeader = fcmBase64Url(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const jwtClaims = fcmBase64Url(JSON.stringify({
    iss: clientEmail,
    scope: "https://www.googleapis.com/auth/firebase.messaging",
    aud: "https://oauth2.googleapis.com/token",
    iat: now,
    exp: now + 3600
  }));
  const unsignedJwt = jwtHeader + "." + jwtClaims;
  const signingKey = await crypto.subtle.importKey(
    "pkcs8",
    fcmPrivateKeyBytes(privateKeyPem),
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["sign"]
  );
  const signature = await crypto.subtle.sign(
    "RSASSA-PKCS1-v1_5",
    signingKey,
    new TextEncoder().encode(unsignedJwt)
  );
  const assertion = unsignedJwt + "." + fcmBase64Url(new Uint8Array(signature));

  const tokenResponse = await fetch("https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion
    })
  });
  const tokenBody = await tokenResponse.json() as { access_token?: string; error?: string };
  if (!tokenResponse.ok || typeof tokenBody.access_token !== "string") {
    console.error(JSON.stringify({
      message: "Firebase OAuth token request failed",
      status: tokenResponse.status,
      error: String(tokenBody.error || "unknown").slice(0, 120)
    }));
    throw new Error("Cloudflare không xác thực được với Firebase. Kiểm tra khóa tài khoản dịch vụ.");
  }

  const sendResponse = await fetch(
    "https://fcm.googleapis.com/v1/projects/" + encodeURIComponent(projectId) + "/messages:send",
    {
      method: "POST",
      headers: {
        Authorization: "Bearer " + tokenBody.access_token,
        "Content-Type": "application/json"
      },
      body: JSON.stringify({
        message: {
          topic,
          data: {
            type: "app_update",
            title: appName + " có bản cập nhật mới",
            body: "Đã có phiên bản " + version + ". Nhấn để mở ứng dụng và kiểm tra cập nhật.",
            version
          },
          android: { priority: "HIGH", ttl: "3600s" }
        }
      })
    }
  );
  const sendText = await sendResponse.text();
  if (!sendResponse.ok) {
    console.error(JSON.stringify({
      message: "Firebase Cloud Messaging send failed",
      status: sendResponse.status,
      response: sendText.slice(0, 400)
    }));
    throw new Error("Firebase từ chối gửi thông báo. Kiểm tra FCM HTTP v1 và quyền Cloud Messaging.");
  }
  let sendBody: { name?: string } = {};
  try { sendBody = JSON.parse(sendText) as { name?: string }; } catch { /* keep accepted fallback */ }
  return String(sendBody.name || "accepted");
}

function randomToken(size = 32): string {
  const bytes = new Uint8Array(size);
  crypto.getRandomValues(bytes);
  return base64UrlEncode(bytes);
}

async function sha256Hex(value: string): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(value));
  return Array.from(new Uint8Array(digest), byte => byte.toString(16).padStart(2, "0")).join("");
}

const MAX_REQUEST_BODY_BYTES = 256 * 1024;

async function readJson<T>(request: Request): Promise<T | null> {
  const declaredLength = Number(request.headers.get("content-length") || "0");
  if (Number.isFinite(declaredLength) && declaredLength > MAX_REQUEST_BODY_BYTES) return null;
  try {
    const body = await request.text();
    if (new TextEncoder().encode(body).byteLength > MAX_REQUEST_BODY_BYTES) return null;
    return JSON.parse(body) as T;
  } catch {
    return null;
  }
}

async function enforceRateLimit(
  binding: RateLimitBinding | undefined,
  key: string,
  env: Env
): Promise<"allowed" | "blocked" | "unavailable"> {
  if (!binding) return env.RUNTIME_ENV === "production" ? "unavailable" : "allowed";
  try {
    const result = await binding.limit({ key });
    return result?.success ? "allowed" : "blocked";
  } catch {
    return "unavailable";
  }
}

function safeGooglePictureUrl(value: unknown): string {
  if (typeof value !== "string" || value.length > 2048) return "";
  try {
    const url = new URL(value);
    const host = url.hostname.toLowerCase();
    if (
      url.protocol !== "https:" ||
      !(host === "googleusercontent.com" || host.endsWith(".googleusercontent.com"))
    ) return "";
    return url.toString();
  } catch {
    return "";
  }
}

function validCoordinate(latitude: unknown, longitude: unknown): boolean {
  return typeof latitude === "number" &&
    Number.isFinite(latitude) &&
    latitude >= -90 &&
    latitude <= 90 &&
    typeof longitude === "number" &&
    Number.isFinite(longitude) &&
    longitude >= -180 &&
    longitude <= 180;
}

function distanceMeters(
  latitudeA: number,
  longitudeA: number,
  latitudeB: number,
  longitudeB: number
): number {
  const earthRadius = 6_371_000;
  const toRadians = (degrees: number) => degrees * Math.PI / 180;
  const latitudeDelta = toRadians(latitudeB - latitudeA);
  const longitudeDelta = toRadians(longitudeB - longitudeA);
  const a = Math.sin(latitudeDelta / 2) ** 2 +
    Math.cos(toRadians(latitudeA)) *
    Math.cos(toRadians(latitudeB)) *
    Math.sin(longitudeDelta / 2) ** 2;
  return 2 * earthRadius * Math.asin(Math.sqrt(Math.min(1, Math.max(0, a))));
}

async function authenticate(request: Request, env: Env): Promise<AuthUser | null> {
  const header = request.headers.get("authorization") || "";
  const match = header.match(/^Bearer ([A-Za-z0-9_-]{40,100})$/);
  if (!match) return null;

  try {
    const now = Math.floor(Date.now() / 1000);
    const tokenHash = await sha256Hex(match[1]);
    const user = await env.DB.prepare(
      "SELECT u.id, u.email, u.display_name, u.picture_url, u.role, u.created_at, u.last_login_at " +
      "FROM sessions s JOIN users u ON u.id = s.user_id " +
      "WHERE s.token_hash = ? AND s.revoked_at IS NULL"
    ).bind(tokenHash).first<AuthUser>();
    if (!user) return null;

    await env.DB.prepare(
      "UPDATE sessions SET last_seen_at = ? WHERE token_hash = ? AND revoked_at IS NULL"
    ).bind(now, tokenHash).run();
    return user;
  } catch {
    return null;
  }
}

async function issueSession(user: AuthUser, env: Env): Promise<string> {
  const token = randomToken(48);
  const now = Math.floor(Date.now() / 1000);
  const expiresAt = 253402300799; // Storage sentinel only; session authorization has no time expiry.
  await env.DB.prepare(
    "INSERT INTO sessions (id, user_id, token_hash, created_at, expires_at, last_seen_at) " +
    "VALUES (?, ?, ?, ?, ?, ?)"
  ).bind(
    crypto.randomUUID(),
    user.id,
    await sha256Hex(token),
    now,
    expiresAt,
    now
  ).run();
  return token;
}

async function createAuthChallenge(
  request: Request,
  env: Env
): Promise<Response> {
  if (!env.GOOGLE_CLIENT_ID || env.GOOGLE_CLIENT_ID.startsWith("REPLACE_")) {
    return failure(request, env, "Google OAuth chưa được cấu hình trên máy chủ", 503);
  }

  const rateLimit = await enforceRateLimit(
    env.AUTH_CHALLENGE_LIMITER,
    "ip:" + (request.headers.get("CF-Connecting-IP") || "unknown"),
    env
  );
  if (rateLimit === "unavailable") {
    return failure(request, env, "Bộ giới hạn yêu cầu đăng nhập chưa sẵn sàng", 503);
  }
  if (rateLimit === "blocked") {
    return failure(request, env, "Quá nhiều yêu cầu đăng nhập. Vui lòng thử lại sau.", 429);
  }

  const id = crypto.randomUUID();
  const nonce = randomToken(32);
  const now = Math.floor(Date.now() / 1000);
  await env.DB.prepare(
    "INSERT INTO auth_challenges (id, nonce_hash, expires_at, created_at) VALUES (?, ?, ?, ?)"
  ).bind(id, await sha256Hex(nonce), now + 300, now).run();

  await env.DB.prepare(
    "DELETE FROM auth_challenges WHERE expires_at <= ? OR consumed_at IS NOT NULL"
  ).bind(now - 300).run();

  return response(request, env, {
    challengeId: id,
    nonce,
    expiresInSeconds: 300
  });
}

async function googleLogin(
  request: Request,
  env: Env
): Promise<{ user: AuthUser; token: string } | Response> {
  const body = await readJson<{
    idToken?: string;
    challengeId?: string;
    nonce?: string;
  }>(request);
  if (
    typeof body?.idToken !== "string" ||
    body.idToken.length > 16000 ||
    typeof body.challengeId !== "string" ||
    body.challengeId.length > 80 ||
    typeof body.nonce !== "string" ||
    body.nonce.length < 20 ||
    body.nonce.length > 200
  ) {
    return failure(request, env, "Thiếu hoặc sai thông tin xác minh đăng nhập", 400);
  }

  const now = Math.floor(Date.now() / 1000);
  const challenge = await env.DB.prepare(
    "SELECT id, nonce_hash, expires_at, consumed_at FROM auth_challenges WHERE id = ?"
  ).bind(body.challengeId).first<AuthChallengeRow>();
  if (!challenge || challenge.consumed_at !== null || challenge.expires_at <= now) {
    return failure(request, env, "Yêu cầu đăng nhập đã hết hạn hoặc đã được sử dụng", 401);
  }

  if (await sha256Hex(body.nonce) !== challenge.nonce_hash) {
    return failure(request, env, "Mã xác thực đăng nhập không hợp lệ", 401);
  }

  let payload: Awaited<ReturnType<typeof jwtVerify>>["payload"];
  try {
    const verified = await jwtVerify(body.idToken, GOOGLE_JWKS, {
      issuer: ["accounts.google.com", "https://accounts.google.com"],
      audience: env.GOOGLE_CLIENT_ID
    });
    payload = verified.payload;
  } catch {
    return failure(request, env, "Google ID token không hợp lệ hoặc đã hết hạn", 401);
  }

  if (typeof payload.nonce !== "string" || payload.nonce !== body.nonce) {
    return failure(request, env, "Google ID token không khớp với yêu cầu đăng nhập hiện tại", 401);
  }

  const email = typeof payload.email === "string" ? payload.email.toLowerCase() : "";
  const googleSub = typeof payload.sub === "string" ? payload.sub : "";
  const emailVerified = payload.email_verified === true || payload.email_verified === "true";
  if (!email || !googleSub || !emailVerified) {
    return failure(request, env, "Tài khoản Google chưa xác minh email", 401);
  }

  // Atomically consume the challenge only after the Google token is fully verified.
  // Concurrent/replayed requests can consume this challenge only once.
  const consumed = await env.DB.prepare(
    "UPDATE auth_challenges SET consumed_at = ? " +
    "WHERE id = ? AND nonce_hash = ? AND consumed_at IS NULL AND expires_at > ?"
  ).bind(now, challenge.id, challenge.nonce_hash, now).run();
  if (consumed.meta.changes !== 1) {
    return failure(request, env, "Yêu cầu đăng nhập này đã được sử dụng", 409);
  }

  const displayName = typeof payload.name === "string" ? payload.name : email;
  const pictureUrl = safeGooglePictureUrl(payload.picture);
  const configuredOwnerSub =
    typeof env.OWNER_GOOGLE_SUB === "string"
      ? env.OWNER_GOOGLE_SUB.trim()
      : "";
  const isConfiguredOwner = configuredOwnerSub.length > 0 && googleSub === configuredOwnerSub;
  const existingUser = await env.DB.prepare(
    "SELECT id, role FROM users WHERE google_sub = ?"
  ).bind(googleSub).first<{ id: string; role: "CUSTOMER" | "OWNER" }>();
  if (isConfiguredOwner && existingUser?.role !== "OWNER") {
    const existingOwner = await env.DB.prepare(
      "SELECT id FROM users WHERE role = 'OWNER' LIMIT 1"
    ).first<{ id: string }>();
    if (existingOwner && existingOwner.id !== existingUser?.id) {
      return failure(request, env, "Tài khoản chủ sở hữu đã được cấu hình trước đó", 409);
    }
  }
  const role: AuthUser["role"] =
    isConfiguredOwner || existingUser?.role === "OWNER" ? "OWNER" : "CUSTOMER";

  await env.DB.prepare(
    "INSERT INTO users (id, google_sub, email, display_name, picture_url, role, created_at, last_login_at) " +
    "VALUES (?, ?, ?, ?, ?, ?, ?, ?) " +
    "ON CONFLICT(google_sub) DO UPDATE SET email = excluded.email, " +
    "display_name = excluded.display_name, picture_url = excluded.picture_url, " +
    "role = excluded.role, last_login_at = excluded.last_login_at"
  ).bind(
    crypto.randomUUID(),
    googleSub,
    email,
    displayName,
    pictureUrl,
    role,
    Date.now(),
    Date.now()
  ).run();

  const user = await env.DB.prepare(
    "SELECT id, email, display_name, picture_url, role, created_at, last_login_at FROM users WHERE google_sub = ?"
  ).bind(googleSub).first<AuthUser>();
  if (!user) return failure(request, env, "Không tạo được tài khoản", 500);

  return { user, token: await issueSession(user, env) };
}

async function canAccessDevice(
  env: Env,
  userId: string,
  deviceId: string,
  permission: "live" | "history"
): Promise<boolean> {
  const column = permission === "live" ? "can_live" : "can_history";
  const row = await env.DB.prepare(
    "SELECT d.id FROM devices d WHERE d.id = ? AND d.owner_user_id = ? " +
    "UNION " +
    "SELECT d.id FROM devices d WHERE d.id = ? AND EXISTS (" +
    "SELECT 1 FROM users viewer WHERE viewer.id = ? AND viewer.role = 'OWNER') " +
    "UNION " +
    "SELECT s.device_id FROM shares s WHERE s.device_id = ? " +
    "AND s.recipient_user_id = ? AND s.status = 'accepted' AND s." + column + " = 1 " +
    "LIMIT 1"
  ).bind(deviceId, userId, deviceId, userId, deviceId, userId).first<{ id: string }>();
  return !!row;
}

async function isDeviceOwner(
  env: Env,
  userId: string,
  deviceId: string
): Promise<boolean> {
  const row = await env.DB.prepare(
    "SELECT id FROM devices WHERE id = ? AND owner_user_id = ?"
  ).bind(deviceId, userId).first<{ id: string }>();
  return !!row;
}


async function notifyUser(
  env: Env,
  userId: string,
  type: string,
  title: string,
  body: string,
  payload: Record<string, unknown> = {}
): Promise<void> {
  await env.DB.prepare(
    "INSERT INTO notifications (id, user_id, type, title, body, payload_json, created_at) " +
    "VALUES (?, ?, ?, ?, ?, ?, ?)"
  ).bind(
    crypto.randomUUID(),
    userId,
    type,
    title,
    body,
    JSON.stringify(payload),
    Date.now()
  ).run();
}


async function evaluateGeofenceTransitions(
  env: Env,
  deviceId: string,
  points: LocationInput[]
): Promise<void> {
  if (points.length === 0) return;

  const fenceResult = await env.DB.prepare(
    "SELECT id, device_id, owner_user_id, name, latitude, longitude, radius_meters " +
    "FROM geofences WHERE device_id = ? AND enabled = 1 ORDER BY created_at ASC LIMIT 50"
  ).bind(deviceId).all<GeofenceRow>();
  const fences = fenceResult.results;
  if (fences.length === 0) return;

  const recipientsResult = await env.DB.prepare(
    "SELECT recipient_user_id FROM shares " +
    "WHERE device_id = ? AND status = 'accepted' AND can_live = 1"
  ).bind(deviceId).all<{ recipient_user_id: string }>();
  const recipientIds = [
    ...new Set(recipientsResult.results.map((row) => row.recipient_user_id))
  ];

  const sortedPoints = [...points].sort((a, b) =>
    a.capturedAt === b.capturedAt
      ? a.id.localeCompare(b.id)
      : a.capturedAt - b.capturedAt
  );

  const batchStatements: D1PreparedStatement[] = [];
  const pendingEvents: Array<{
    statementIndex: number;
    fence: GeofenceRow;
    point: LocationInput;
    type: "entered" | "exited";
    distance: number;
  }> = [];

  for (const fence of fences) {
    const previous = await env.DB.prepare(
      "SELECT is_inside, last_captured_at, last_location_id " +
      "FROM geofence_states WHERE geofence_id = ?"
    ).bind(fence.id).first<GeofenceStateRow>();

    let state: GeofenceStateRow | null = previous
      ? { ...previous }
      : null;

    for (const point of sortedPoints) {
      if (state && (
        point.capturedAt < state.last_captured_at ||
        (point.capturedAt === state.last_captured_at &&
          point.id.localeCompare(state.last_location_id) <= 0)
      )) {
        continue;
      }

      const distance = distanceMeters(
        point.latitude,
        point.longitude,
        fence.latitude,
        fence.longitude
      );
      const isInside = distance <= fence.radius_meters;
      const priorInside = state ? state.is_inside === 1 : null;

      if (priorInside !== null && priorInside !== isInside) {
        const eventType = isInside ? "entered" : "exited";
        const statementIndex = batchStatements.length;
        batchStatements.push(
          env.DB.prepare(
            "INSERT OR IGNORE INTO geofence_events " +
            "(id, geofence_id, device_id, location_id, event_type, distance_meters, captured_at, created_at) " +
            "VALUES (?, ?, ?, ?, ?, ?, ?, ?)"
          ).bind(
            crypto.randomUUID(),
            fence.id,
            deviceId,
            point.id,
            eventType,
            distance,
            Math.trunc(point.capturedAt),
            Date.now()
          )
        );
        pendingEvents.push({
          statementIndex,
          fence,
          point,
          type: eventType,
          distance
        });
      }

      state = {
        is_inside: isInside ? 1 : 0,
        last_captured_at: Math.trunc(point.capturedAt),
        last_location_id: point.id
      };
    }

    if (state) {
      batchStatements.push(
        env.DB.prepare(
          "INSERT INTO geofence_states " +
          "(geofence_id, is_inside, last_captured_at, last_location_id, updated_at) " +
          "VALUES (?, ?, ?, ?, ?) " +
          "ON CONFLICT(geofence_id) DO UPDATE SET " +
          "is_inside = excluded.is_inside, " +
          "last_captured_at = excluded.last_captured_at, " +
          "last_location_id = excluded.last_location_id, " +
          "updated_at = excluded.updated_at"
        ).bind(
          fence.id,
          state.is_inside,
          state.last_captured_at,
          state.last_location_id,
          Date.now()
        )
      );
    }
  }

  if (batchStatements.length === 0) return;
  const results = await env.DB.batch(batchStatements);

  for (const event of pendingEvents) {
    if ((results[event.statementIndex]?.meta.changes ?? 0) < 1) continue;

    const entered = event.type === "entered";
    const title = entered ? "Thiết bị đã vào vùng" : "Thiết bị đã ra khỏi vùng";
    const message = "Thiết bị " + deviceId +
      (entered ? " đã đi vào " : " đã rời khỏi ") + event.fence.name;
    const payload = {
      deviceId,
      geofenceId: event.fence.id,
      locationId: event.point.id,
      eventType: event.type,
      distanceMeters: Math.round(event.distance),
      capturedAt: event.point.capturedAt
    };

    await notifyUser(
      env,
      event.fence.owner_user_id,
      "geofence_" + event.type,
      title,
      message,
      payload
    );

    for (const recipientId of recipientIds) {
      await notifyUser(
        env,
        recipientId,
        "geofence_" + event.type,
        title,
        message,
        payload
      );
    }
  }
}

async function notifyOfflineDevices(env: Env): Promise<void> {
  const cutoff = Date.now() - 10 * 60 * 1000;
  const rows = await env.DB.prepare(
    "SELECT id, owner_user_id, name, last_seen_at FROM devices " +
    "WHERE last_seen_at < ? AND offline_alert_at IS NULL LIMIT 200"
  ).bind(cutoff).all<{
    id: string;
    owner_user_id: string;
    name: string;
    last_seen_at: number;
  }>();

  for (const device of rows.results) {
    await notifyUser(
      env,
      device.owner_user_id,
      "device_offline",
      "Thiết bị mất kết nối",
      device.name + " chưa gửi vị trí trong hơn 10 phút",
      { deviceId: device.id, lastSeenAt: device.last_seen_at }
    );

    const recipients = await env.DB.prepare(
      "SELECT recipient_user_id FROM shares " +
      "WHERE device_id = ? AND status = 'accepted' AND can_live = 1"
    ).bind(device.id).all<{ recipient_user_id: string }>();

    for (const recipient of recipients.results) {
      await notifyUser(
        env,
        recipient.recipient_user_id,
        "shared_device_offline",
        "Thiết bị được chia sẻ mất kết nối",
        device.name + " chưa gửi vị trí trong hơn 10 phút",
        { deviceId: device.id, lastSeenAt: device.last_seen_at }
      );
    }

    await env.DB.prepare(
      "UPDATE devices SET offline_alert_at = ? WHERE id = ? AND offline_alert_at IS NULL"
    ).bind(Date.now(), device.id).run();
  }
}

async function handleNotifications(
  request: Request,
  env: Env,
  user: AuthUser,
  url: URL
): Promise<Response | null> {
  if (url.pathname === "/notifications" && request.method === "GET") {
    const result = await env.DB.prepare(
      "SELECT id, type, title, body, payload_json, created_at " +
      "FROM notifications WHERE user_id = ? AND read_at IS NULL " +
      "ORDER BY created_at DESC LIMIT 100"
    ).bind(user.id).all();
    return response(request, env, { notifications: result.results });
  }

  const readMatch = url.pathname.match(/^\/notifications\/([^/]+)\/read$/);
  if (readMatch && request.method === "POST") {
    const id = decodeURIComponent(readMatch[1]);
    const result = await env.DB.prepare(
      "UPDATE notifications SET read_at = ? WHERE id = ? AND user_id = ? AND read_at IS NULL"
    ).bind(Date.now(), id, user.id).run();
    return response(request, env, { read: result.meta.changes > 0 });
  }

  return null;
}

async function handleAdmin(
  request: Request,
  env: Env,
  user: AuthUser,
  url: URL
): Promise<Response | null> {
  if (!url.pathname.startsWith("/admin/")) return null;
  if (user.role !== "OWNER") return failure(request, env, "Chỉ chủ sở hữu được xem mục này", 403);

  if (url.pathname === "/admin/app-update-policy" && request.method === "POST") {
    const body = await readJson<{ announcement?: unknown; version?: unknown; manifest?: unknown }>(request) || {};
    if (body.announcement !== true) {
      return failure(request, env, "Chỉ chấp nhận thông báo cập nhật không bắt buộc", 400);
    }
    const version = typeof body.version === "string" ? body.version.trim() : "";
    const manifest = body.manifest && typeof body.manifest === "object" && !Array.isArray(body.manifest)
      ? body.manifest as Record<string, unknown> : null;
    const applicationId = typeof manifest?.applicationId === "string" ? manifest.applicationId.trim() : "";
    const manifestVersion = typeof manifest?.versionName === "string" ? manifest.versionName.trim() : "";
    const downloadUrl = typeof manifest?.downloadUrl === "string" ? manifest.downloadUrl.trim() : "";
    const sha256 = typeof manifest?.sha256 === "string" ? manifest.sha256.trim().toLowerCase() : "";
    let parsedUrl: URL | null = null;
    try { parsedUrl = new URL(downloadUrl); } catch { parsedUrl = null; }
    if (!/^[0-9A-Za-z._+-]{1,40}$/.test(version) || applicationId !== "com.huyhoa.gpslio" ||
        manifestVersion !== version || !parsedUrl || parsedUrl.protocol !== "https:" ||
        parsedUrl.hostname !== "gps-lio-updates.gps-lio.workers.dev" ||
        !/^\/v1\/download\/[A-Za-z0-9._%+-]{1,180}$/.test(parsedUrl.pathname) ||
        !/^[a-f0-9]{64}$/.test(sha256)) {
      return failure(request, env, "Manifest không khớp ứng dụng, phiên bản, đường tải hoặc SHA-256 hợp lệ", 400);
    }
    const announcedManifest = {
      applicationId, versionName: version,
      tag: typeof manifest?.tag === "string" ? manifest.tag.slice(0, 180) : "",
      downloadUrl: parsedUrl.toString(), sha256,
      releaseNotes: typeof manifest?.releaseNotes === "string" ? manifest.releaseNotes.slice(0, 1200) : ""
    };

    // Persist the exact OWNER-approved release first. Push notifications are optional.
    const previous = await env.DB.prepare(
      "SELECT updated_at FROM app_update_policy WHERE id = 1"
    ).first<{ updated_at: number }>();
    const now = Math.max(Math.floor(Date.now() / 1000), Number(previous?.updated_at || 0) + 1);
    await env.DB.prepare(
      "INSERT INTO app_update_policy (id, mandatory, required_version, announced_manifest_json, updated_at, updated_by_user_id) " +
      "VALUES (1, 0, ?, ?, ?, ?) " +
      "ON CONFLICT(id) DO UPDATE SET mandatory = 0, required_version = excluded.required_version, " +
      "announced_manifest_json = excluded.announced_manifest_json, updated_at = excluded.updated_at, " +
      "updated_by_user_id = excluded.updated_by_user_id"
    ).bind(version, JSON.stringify(announcedManifest), now, user.id).run();

    let notificationSent = false;
    let pushMessageId: string | null = null;
    try {
      pushMessageId = await sendFcmTopicUpdate(env, "gps-lio-update-notices", "GPS-LIO", version);
      notificationSent = true;
    } catch (error) {
      console.error(JSON.stringify({
        message: "GPS-LIO update was published but optional FCM push was not sent",
        error: error instanceof Error ? "fcm_send_failed" : "unknown"
      }));
    }
    return response(request, env, {
      updated: true, announcementSent: true, notificationSent,
      ...(pushMessageId ? { pushMessageId } : {}),
      target: "gps-lio-update-notices", version,
      mandatory: false, requiredVersion: version, announcedManifest, updatedAt: now,
      notificationError: notificationSent ? null : "fcm_unavailable"
    });
  }

  if (url.pathname === "/admin/users" && request.method === "GET") {
    const result = await env.DB.prepare(
      "SELECT u.id, u.email, u.display_name, u.picture_url, u.role, u.created_at, u.last_login_at, " +
      "(SELECT COUNT(*) FROM sessions s WHERE s.user_id = u.id) AS sign_in_count, " +
      "(SELECT COUNT(*) FROM sessions s WHERE s.user_id = u.id AND s.revoked_at IS NULL) AS active_session_count, " +
      "(SELECT MAX(s.last_seen_at) FROM sessions s WHERE s.user_id = u.id) AS last_session_activity_at " +
      "FROM users u ORDER BY u.created_at DESC LIMIT 500"
    ).all();
    return response(request, env, { users: result.results });
  }

  if (url.pathname === "/admin/devices" && request.method === "GET") {
    const result = await env.DB.prepare(
      "SELECT d.id, d.name, d.device_model, d.owner_user_id, u.email AS owner_email, " +
      "d.created_at, d.last_seen_at, d.offline_alert_at, d.technical_info_json " +
      "FROM devices d JOIN users u ON u.id = d.owner_user_id " +
      "ORDER BY d.last_seen_at DESC LIMIT 1000"
    ).all();
    return response(request, env, { devices: result.results });
  }

  return failure(request, env, "Không tìm thấy API quản trị", 404);
}

async function handleGroups(
  request: Request,
  env: Env,
  user: AuthUser,
  url: URL
): Promise<Response | null> {
  if (url.pathname === "/groups" && request.method === "GET") {
    const result = await env.DB.prepare(
      "SELECT DISTINCT g.id, g.name, g.owner_user_id, g.created_at, " +
      "COALESCE(gm.status, 'owner') AS my_status, " +
      "(SELECT COUNT(*) FROM group_members gm2 WHERE gm2.group_id = g.id AND gm2.status = 'accepted') AS member_count, " +
      "(SELECT COUNT(*) FROM group_devices gd WHERE gd.group_id = g.id) AS device_count " +
      "FROM gps_groups g LEFT JOIN group_members gm ON gm.group_id = g.id AND gm.user_id = ? " +
      "WHERE g.owner_user_id = ? OR gm.user_id = ? " +
      "ORDER BY g.created_at DESC"
    ).bind(user.id, user.id, user.id).all();
    return response(request, env, { groups: result.results });
  }

  if (url.pathname === "/groups" && request.method === "POST") {
    const body = await readJson<{ name?: string }>(request);
    if (!body?.name?.trim()) return failure(request, env, "Cần nhập tên nhóm");
    const id = crypto.randomUUID();
    const now = Date.now();
    await env.DB.batch([
      env.DB.prepare(
        "INSERT INTO gps_groups (id, owner_user_id, name, created_at) VALUES (?, ?, ?, ?)"
      ).bind(id, user.id, body.name.trim(), now),
      env.DB.prepare(
        "INSERT INTO group_members (id, group_id, user_id, role, status, created_at) " +
        "VALUES (?, ?, ?, 'owner', 'accepted', ?)"
      ).bind(crypto.randomUUID(), id, user.id, now)
    ]);
    return response(request, env, { id, name: body.name.trim() }, 201);
  }

  const inviteMatch = url.pathname.match(/^\/groups\/([^/]+)\/members$/);
  if (inviteMatch && request.method === "POST") {
    const groupId = decodeURIComponent(inviteMatch[1]);
    const body = await readJson<{ email?: string }>(request);
    if (!body?.email?.trim()) return failure(request, env, "Cần nhập email thành viên");
    const group = await env.DB.prepare(
      "SELECT id, owner_user_id, name FROM gps_groups WHERE id = ?"
    ).bind(groupId).first<{ id: string; owner_user_id: string; name: string }>();
    if (!group || group.owner_user_id !== user.id) {
      return failure(request, env, "Chỉ chủ nhóm được mời thành viên", 403);
    }
    const target = await env.DB.prepare(
      "SELECT id FROM users WHERE email = ? COLLATE NOCASE"
    ).bind(body.email.trim().toLowerCase()).first<{ id: string }>();
    if (!target) return failure(request, env, "Email này chưa đăng ký GPS-LIO", 404);
    const now = Date.now();
    await env.DB.prepare(
      "INSERT INTO group_members (id, group_id, user_id, role, status, created_at) " +
      "VALUES (?, ?, ?, 'member', 'pending', ?) " +
      "ON CONFLICT(group_id, user_id) DO UPDATE SET status = 'pending', created_at = excluded.created_at"
    ).bind(crypto.randomUUID(), groupId, target.id, now).run();
    await notifyUser(
      env,
      target.id,
      "group_invitation",
      "Lời mời tham gia nhóm",
      "Bạn được mời vào nhóm " + group.name,
      { groupId }
    );
    return response(request, env, { groupId, status: "pending" }, 201);
  }

  const acceptGroupMatch = url.pathname.match(/^\/groups\/([^/]+)\/accept$/);
  if (acceptGroupMatch && request.method === "POST") {
    const groupId = decodeURIComponent(acceptGroupMatch[1]);
    const result = await env.DB.prepare(
      "UPDATE group_members SET status = 'accepted' " +
      "WHERE group_id = ? AND user_id = ? AND status = 'pending'"
    ).bind(groupId, user.id).run();
    if (!result.meta.changes) return failure(request, env, "Không có lời mời nhóm đang chờ", 404);
    return response(request, env, { groupId, status: "accepted" });
  }

  const groupDevicesMatch = url.pathname.match(/^\/groups\/([^/]+)\/devices$/);
  if (groupDevicesMatch && request.method === "GET") {
    const groupId = decodeURIComponent(groupDevicesMatch[1]);
    const member = await env.DB.prepare(
      "SELECT g.id FROM gps_groups g LEFT JOIN group_members gm ON gm.group_id = g.id " +
      "WHERE g.id = ? AND (g.owner_user_id = ? OR (gm.user_id = ? AND gm.status = 'accepted'))"
    ).bind(groupId, user.id, user.id).first<{ id: string }>();
    if (!member) return failure(request, env, "Bạn không thuộc nhóm này", 403);
    const result = await env.DB.prepare(
      "SELECT d.id, d.name, d.device_model, d.owner_user_id, u.email AS owner_email, " +
      "d.last_seen_at FROM group_devices gd " +
      "JOIN devices d ON d.id = gd.device_id " +
      "JOIN users u ON u.id = d.owner_user_id " +
      "WHERE gd.group_id = ? ORDER BY d.name"
    ).bind(groupId).all();
    return response(request, env, {
      devices: result.results,
      note: "Thành viên nhóm chỉ nhìn thấy danh sách. Muốn xem vị trí, chủ thiết bị vẫn phải chia sẻ riêng và người nhận phải chấp nhận."
    });
  }

  if (groupDevicesMatch && request.method === "POST") {
    const groupId = decodeURIComponent(groupDevicesMatch[1]);
    const body = await readJson<{ deviceId?: string }>(request);
    if (!body?.deviceId) return failure(request, env, "Thiếu mã thiết bị");
    const group = await env.DB.prepare(
      "SELECT id, owner_user_id FROM gps_groups WHERE id = ?"
    ).bind(groupId).first<{ id: string; owner_user_id: string }>();
    if (!group || group.owner_user_id !== user.id) {
      return failure(request, env, "Chỉ chủ nhóm được thêm thiết bị", 403);
    }
    if (!(await isDeviceOwner(env, user.id, body.deviceId))) {
      return failure(request, env, "Bạn chỉ có thể thêm thiết bị do mình sở hữu", 403);
    }
    await env.DB.prepare(
      "INSERT OR IGNORE INTO group_devices (group_id, device_id, added_by, created_at) VALUES (?, ?, ?, ?)"
    ).bind(groupId, body.deviceId, user.id, Date.now()).run();
    return response(request, env, { groupId, deviceId: body.deviceId }, 201);
  }

  const removeDeviceMatch = url.pathname.match(/^\/groups\/([^/]+)\/devices\/([^/]+)$/);
  if (removeDeviceMatch && request.method === "DELETE") {
    const groupId = decodeURIComponent(removeDeviceMatch[1]);
    const deviceId = decodeURIComponent(removeDeviceMatch[2]);
    const group = await env.DB.prepare(
      "SELECT owner_user_id FROM gps_groups WHERE id = ?"
    ).bind(groupId).first<{ owner_user_id: string }>();
    if (!group || group.owner_user_id !== user.id) {
      return failure(request, env, "Chỉ chủ nhóm được gỡ thiết bị", 403);
    }
    await env.DB.prepare(
      "DELETE FROM group_devices WHERE group_id = ? AND device_id = ?"
    ).bind(groupId, deviceId).run();
    return response(request, env, { removed: true });
  }

  const removeMemberMatch = url.pathname.match(/^\/groups\/([^/]+)\/members\/([^/]+)$/);
  if (removeMemberMatch && request.method === "DELETE") {
    const groupId = decodeURIComponent(removeMemberMatch[1]);
    const memberId = decodeURIComponent(removeMemberMatch[2]);
    const group = await env.DB.prepare(
      "SELECT owner_user_id FROM gps_groups WHERE id = ?"
    ).bind(groupId).first<{ owner_user_id: string }>();
    if (!group || (group.owner_user_id !== user.id && memberId !== user.id)) {
      return failure(request, env, "Không có quyền gỡ thành viên", 403);
    }
    if (memberId === group.owner_user_id) {
      return failure(request, env, "Không thể tự gỡ chủ nhóm");
    }
    await env.DB.prepare(
      "DELETE FROM group_members WHERE group_id = ? AND user_id = ?"
    ).bind(groupId, memberId).run();
    return response(request, env, { removed: true });
  }

  return null;
}

function sanitizeDeviceTechnicalInfo(value: unknown): string {
  if (!value || typeof value !== "object" || Array.isArray(value)) return "{}";
  const input = value as Record<string, unknown>;
  const text = (key: string, maxLength: number): string => {
    const raw = input[key];
    return typeof raw === "string"
      ? raw.replace(/[\x00-\x1f\x7f]/g, "").trim().slice(0, maxLength)
      : "";
  };
  const integer = (key: string, maxValue: number): number | null => {
    const raw = input[key];
    return typeof raw === "number" && Number.isSafeInteger(raw) && raw >= 0 && raw <= maxValue
      ? raw
      : null;
  };
  return JSON.stringify({
    manufacturer: text("manufacturer", 80),
    model: text("model", 100),
    brand: text("brand", 80),
    product: text("product", 100),
    deviceCodeName: text("deviceCodeName", 100),
    supportedAbis: text("supportedAbis", 300),
    androidVersion: text("androidVersion", 40),
    sdkInt: integer("sdkInt", 1000),
    appVersionName: text("appVersionName", 40),
    appVersionCode: integer("appVersionCode", 2147483647),
    localeTag: text("localeTag", 40),
    timeZoneId: text("timeZoneId", 80),
    screenWidthPx: integer("screenWidthPx", 20000),
    screenHeightPx: integer("screenHeightPx", 20000),
    densityDpi: integer("densityDpi", 2000)
  });
}

async function handleDevices(
  request: Request,
  env: Env,
  user: AuthUser,
  url: URL
): Promise<Response | null> {
  if (url.pathname === "/devices" && request.method === "GET") {
    const result = await env.DB.prepare(
      "SELECT DISTINCT d.id, d.name, d.device_model, d.owner_user_id, " +
      "owner.email AS owner_email, owner.display_name AS owner_display_name, " +
      "owner.picture_url AS owner_picture_url, d.created_at, d.last_seen_at, " +
      "CASE WHEN d.owner_user_id = ? OR ? = 'OWNER' THEN 1 ELSE COALESCE(s.can_live, 0) END AS can_live, " +
      "CASE WHEN d.owner_user_id = ? OR ? = 'OWNER' THEN 1 ELSE COALESCE(s.can_history, 0) END AS can_history " +
      "FROM devices d JOIN users owner ON owner.id = d.owner_user_id " +
      "LEFT JOIN shares s ON s.device_id = d.id " +
      "AND s.recipient_user_id = ? AND s.status = 'accepted' " +
      "WHERE ? = 'OWNER' OR d.owner_user_id = ? OR s.id IS NOT NULL " +
      "ORDER BY d.last_seen_at DESC"
    ).bind(
      user.id, user.role,
      user.id, user.role,
      user.id, user.role, user.id
    ).all();
    return response(request, env, { devices: result.results });
  }

  if (url.pathname === "/devices" && request.method === "POST") {
    const body = await readJson<{
      id?: string;
      name?: string;
      deviceModel?: string;
      deviceKey?: string;
      deviceInfo?: unknown;
    }>(request);
    if (!body?.name?.trim()) return failure(request, env, "Thiếu tên thiết bị");

    const incomingName = body.name.trim();
    const incomingModel = body.deviceModel?.trim() || "";
    const looksLikeModelCode = /^[A-Za-z0-9_-]{5,}$/.test(incomingName) &&
      /[A-Za-z]/.test(incomingName) &&
      /[0-9]/.test(incomingName);
    const manufacturer = incomingModel.split(/\s+/)[0]
      ?.replace(/^./, (character) => character.toUpperCase()) || "Android";
    const displayName = looksLikeModelCode
      ? "Điện thoại " + manufacturer
      : incomingName;

    const requestedId = body.id?.trim() || crypto.randomUUID();
    if (requestedId.length > 100) return failure(request, env, "Mã thiết bị quá dài");

    const deviceKey = typeof body.deviceKey === "string" ? body.deviceKey.trim() : "";
    const deviceTechnicalInfoJson = sanitizeDeviceTechnicalInfo(body.deviceInfo);
    if (deviceKey && !/^[a-f0-9]{64}$/.test(deviceKey)) {
      return failure(request, env, "Mã nhận diện thiết bị không hợp lệ");
    }

    const existingById = await env.DB.prepare(
      "SELECT id, owner_user_id FROM devices WHERE id = ?"
    ).bind(requestedId).first<{ id: string; owner_user_id: string }>();

    if (existingById && existingById.owner_user_id !== user.id) {
      return failure(request, env, "Mã thiết bị đã thuộc tài khoản khác", 409);
    }

    let existing = deviceKey
      ? await env.DB.prepare(
          "SELECT id, owner_user_id FROM devices WHERE owner_user_id = ? AND device_key = ?"
        ).bind(user.id, deviceKey).first<{ id: string; owner_user_id: string }>()
      : null;

    if (existing && existingById && existing.id !== existingById.id) {
      return failure(
        request,
        env,
        "Thiết bị này đã có bản ghi khác. Hãy tải lại danh sách thiết bị và thử lại.",
        409
      );
    }

    existing = existing || existingById;

    // Resolve a pre-merge installation ID to its canonical device record.
    // This is exact ID mapping, not a guess based on model/name.
    const alias = !existing && requestedId
      ? await env.DB.prepare(
          "SELECT canonical_device_id, owner_user_id FROM device_aliases " +
          "WHERE legacy_device_id = ?"
        ).bind(requestedId).first<{
          canonical_device_id: string;
          owner_user_id: string;
        }>()
      : null;

    if (alias && alias.owner_user_id !== user.id) {
      return failure(request, env, "Mã thiết bị cũ không thuộc tài khoản này", 409);
    }

    if (alias) {
      const canonical = await env.DB.prepare(
        "SELECT id, owner_user_id FROM devices WHERE id = ? AND owner_user_id = ?"
      ).bind(alias.canonical_device_id, user.id).first<{
        id: string;
        owner_user_id: string;
      }>();
      if (!canonical) {
        return failure(request, env, "Không tìm thấy thiết bị đã gộp", 409);
      }
      if (existing && existing.id !== canonical.id) {
        return failure(request, env, "Mã thiết bị cũ và mã nhận diện ổn định không khớp", 409);
      }
      existing = canonical;
    }

    const id = existing?.id || requestedId;
    const now = Date.now();
    if (existing) {
      await env.DB.prepare(
        "UPDATE devices SET name = ?, device_model = ?, last_seen_at = ?, " +
        "offline_alert_at = NULL, device_key = CASE WHEN ? = '' THEN device_key ELSE ? END, " +
        "technical_info_json = CASE WHEN ? = '{}' THEN technical_info_json ELSE ? END " +
        "WHERE id = ? AND owner_user_id = ?"
      ).bind(
        displayName,
        incomingModel,
        now,
        deviceKey,
        deviceKey,
        deviceTechnicalInfoJson,
        deviceTechnicalInfoJson,
        id,
        user.id
      ).run();
    } else {
      await env.DB.prepare(
        "INSERT INTO devices " +
        "(id, owner_user_id, name, device_model, created_at, last_seen_at, device_key, technical_info_json) " +
        "VALUES (?, ?, ?, ?, ?, ?, ?, ?)"
      ).bind(
        id,
        user.id,
        displayName,
        incomingModel,
        now,
        now,
        deviceKey || null,
        deviceTechnicalInfoJson
      ).run();
    }

    if (!existing) {
      await notifyUser(
        env,
        user.id,
        "device_added",
        "Đã thêm thiết bị",
        displayName + " đã được thêm vào tài khoản",
        { deviceId: id }
      );
      const admin = await env.DB.prepare(
        "SELECT id FROM users WHERE role = 'OWNER' ORDER BY last_login_at DESC LIMIT 1"
      ).first<{ id: string }>();
      if (admin && admin.id !== user.id) {
        await notifyUser(
          env,
          admin.id,
          "new_user_device",
          "Có thiết bị mới",
          displayName + " vừa được đăng ký",
          { deviceId: id, ownerUserId: user.id }
        );
      }
    }

    return response(request, env, { id, ownerUserId: user.id }, existing ? 200 : 201);
  }

  return null;
}


async function handleLiveOverview(
  request: Request,
  env: Env,
  user: AuthUser,
  url: URL
): Promise<Response | null> {
  if (url.pathname !== "/live" || request.method !== "GET") return null;

  const result = await env.DB.prepare(
    "SELECT d.id AS device_id, d.name AS device_name, d.owner_user_id, " +
    "owner.display_name AS owner_display_name, owner.picture_url AS owner_picture_url, " +
    "l.latitude, l.longitude, l.accuracy_meters, l.captured_at " +
    "FROM devices d " +
    "JOIN users owner ON owner.id = d.owner_user_id " +
    "JOIN locations l ON l.device_id = d.id " +
    "WHERE (? = 'OWNER' OR d.owner_user_id = ? OR EXISTS (" +
    "SELECT 1 FROM shares s WHERE s.device_id = d.id " +
    "AND s.recipient_user_id = ? AND s.status = 'accepted' AND s.can_live = 1)) " +
    "AND NOT EXISTS (" +
    "SELECT 1 FROM locations newer WHERE newer.device_id = l.device_id " +
    "AND (newer.captured_at > l.captured_at OR " +
    "(newer.captured_at = l.captured_at AND newer.id > l.id))) " +
    "ORDER BY owner.display_name, d.name"
  ).bind(user.role, user.id, user.id).all();

  return response(request, env, { locations: result.results });
}

async function handleLocationRoutes(
  request: Request,
  env: Env,
  user: AuthUser,
  url: URL
): Promise<Response | null> {
  const locationMatch = url.pathname.match(/^\/devices\/([^/]+)\/locations$/);
  if (locationMatch && request.method === "POST") {
    const deviceId = decodeURIComponent(locationMatch[1]);
    if (!(await isDeviceOwner(env, user.id, deviceId))) {
      return failure(request, env, "Không có quyền gửi vị trí cho thiết bị này", 403);
    }

    const body = await readJson<{ locations?: LocationInput[] }>(request);
    const input = Array.isArray(body?.locations) ? body.locations.slice(0, MAX_BATCH_SIZE) : [];
    if (input.length === 0) return failure(request, env, "Không có điểm vị trí để đồng bộ");

    const now = Date.now();
    const statements: D1PreparedStatement[] = [];
    const accepted: LocationInput[] = [];

    for (const item of input) {
      if (!item.id || item.id.length > 100 ||
          !validCoordinate(item.latitude, item.longitude) ||
          typeof item.capturedAt !== "number" ||
          !Number.isFinite(item.capturedAt)) {
        continue;
      }
      accepted.push(item);
      statements.push(
        env.DB.prepare(
          "INSERT OR IGNORE INTO locations " +
          "(id, device_id, latitude, longitude, accuracy_meters, speed_meters_per_second, altitude_meters, acceleration_meters_per_second_squared, motion_state, captured_at, received_at) " +
          "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)"
        ).bind(
          item.id,
          deviceId,
          item.latitude,
          item.longitude,
          item.accuracyMeters ?? null,
          item.speedMetersPerSecond ?? null,
          item.altitudeMeters ?? null,
          item.accelerationMetersPerSecondSquared ?? null,
          typeof item.motionState === "string" && /^[A-Z_]{2,24}$/.test(item.motionState)
            ? item.motionState
            : "UNKNOWN",
          Math.trunc(item.capturedAt),
          now
        )
      );
    }

    if (statements.length === 0) return failure(request, env, "Không có điểm vị trí hợp lệ");
    await env.DB.batch(statements);
    await evaluateGeofenceTransitions(env, deviceId, accepted);
    const deviceStatus = await env.DB.prepare(
      "SELECT owner_user_id, name, offline_alert_at FROM devices WHERE id = ?"
    ).bind(deviceId).first<{
      owner_user_id: string;
      name: string;
      offline_alert_at: number | null;
    }>();

    if (deviceStatus?.offline_alert_at) {
      await notifyUser(
        env,
        deviceStatus.owner_user_id,
        "device_online",
        "Thiết bị đã kết nối lại",
        deviceStatus.name + " đã gửi vị trí trở lại",
        { deviceId }
      );
      const recipients = await env.DB.prepare(
        "SELECT recipient_user_id FROM shares WHERE device_id = ? AND status = 'accepted' AND can_live = 1"
      ).bind(deviceId).all<{ recipient_user_id: string }>();
      for (const recipient of recipients.results) {
        await notifyUser(
          env,
          recipient.recipient_user_id,
          "shared_device_online",
          "Thiết bị được chia sẻ đã kết nối lại",
          deviceStatus.name + " đã gửi vị trí trở lại",
          { deviceId }
        );
      }
    }

    // Keep the online timestamp fresh at most once per minute to reduce D1 writes.
    // A device returning from an offline alert is updated immediately.
    await env.DB.prepare(
      "UPDATE devices SET last_seen_at = ?, offline_alert_at = NULL " +
      "WHERE id = ? AND (offline_alert_at IS NOT NULL OR last_seen_at <= ?)"
    ).bind(now, deviceId, now - 60_000).run();

    const latest = accepted[accepted.length - 1];
    const room = env.LIVE_ROOMS.get(env.LIVE_ROOMS.idFromName(deviceId));
    await room.fetch("https://live.internal/publish", {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({
        deviceId,
        id: latest.id,
        latitude: latest.latitude,
        longitude: latest.longitude,
        accuracyMeters: latest.accuracyMeters ?? null,
        capturedAt: latest.capturedAt
      })
    });

    return response(request, env, {
      accepted: statements.length,
      note: "Điểm trùng được bỏ qua theo mã vị trí duy nhất"
    });
  }

  const historyMatch = url.pathname.match(/^\/devices\/([^/]+)\/history$/);
  if (historyMatch && request.method === "GET") {
    const deviceId = decodeURIComponent(historyMatch[1]);
    if (!(await canAccessDevice(env, user.id, deviceId, "history"))) {
      return failure(request, env, "Không có quyền xem lịch sử thiết bị", 403);
    }

    const requestedLimit = Number(url.searchParams.get("limit") || 200);
    const limit = Math.min(Math.max(Number.isFinite(requestedLimit) ? requestedLimit : 200, 1), MAX_HISTORY_PAGE);
    const before = Number(url.searchParams.get("before") || Number.MAX_SAFE_INTEGER);
    const beforeId = url.searchParams.get("beforeId");

    const result = beforeId
      ? await env.DB.prepare(
          "SELECT id, latitude, longitude, accuracy_meters, speed_meters_per_second, " +
          "altitude_meters, acceleration_meters_per_second_squared, motion_state, captured_at FROM locations " +
          "WHERE device_id = ? AND (captured_at < ? OR (captured_at = ? AND id < ?)) " +
          "ORDER BY captured_at DESC, id DESC LIMIT ?"
        ).bind(deviceId, before, before, beforeId, limit + 1).all()
      : await env.DB.prepare(
          "SELECT id, latitude, longitude, accuracy_meters, speed_meters_per_second, " +
          "altitude_meters, captured_at FROM locations " +
          "WHERE device_id = ? AND captured_at < ? " +
          "ORDER BY captured_at DESC, id DESC LIMIT ?"
        ).bind(deviceId, before, limit + 1).all();

    const rows = result.results.slice(0, limit);
    const hasMore = result.results.length > limit;
    const lastRow = rows.length > 0 ? rows[rows.length - 1] as { id: string; captured_at: number } : null;
    const nextCursor = hasMore && lastRow
      ? { before: Number(lastRow.captured_at), beforeId: lastRow.id }
      : null;

    return response(request, env, { locations: rows, nextCursor });
  }

  const liveMatch = url.pathname.match(/^\/devices\/([^/]+)\/live$/);
  if (liveMatch && request.method === "GET") {
    const deviceId = decodeURIComponent(liveMatch[1]);
    if (!(await canAccessDevice(env, user.id, deviceId, "live"))) {
      return failure(request, env, "Không có quyền xem vị trí trực tiếp", 403);
    }
    const latest = await env.DB.prepare(
      "SELECT id, latitude, longitude, accuracy_meters, captured_at " +
      "FROM locations WHERE device_id = ? ORDER BY captured_at DESC LIMIT 1"
    ).bind(deviceId).first();
    return response(request, env, { location: latest });
  }

  const deleteHistoryMatch = url.pathname.match(/^\/devices\/([^/]+)\/history$/);
  if (deleteHistoryMatch && request.method === "DELETE") {
    const deviceId = decodeURIComponent(deleteHistoryMatch[1]);
    if (!(await isDeviceOwner(env, user.id, deviceId))) {
      return failure(request, env, "Chỉ chủ thiết bị được xóa lịch sử", 403);
    }
    const result = await env.DB.prepare(
      "DELETE FROM locations WHERE device_id = ?"
    ).bind(deviceId).run();
    return response(request, env, { deleted: result.meta.changes });
  }

  return null;
}

async function handleShares(
  request: Request,
  env: Env,
  user: AuthUser,
  url: URL
): Promise<Response | null> {
  if (url.pathname === "/shares" && request.method === "GET") {
    const result = await env.DB.prepare(
      "SELECT s.id, s.device_id, s.owner_user_id, s.recipient_user_id, " +
      "s.can_live, s.can_history, s.status, s.created_at, s.accepted_at, " +
      "d.name AS device_name, recipient.email AS recipient_email, " +
      "owner.email AS owner_email " +
      "FROM shares s JOIN devices d ON d.id = s.device_id " +
      "JOIN users recipient ON recipient.id = s.recipient_user_id " +
      "JOIN users owner ON owner.id = s.owner_user_id " +
      "WHERE s.owner_user_id = ? OR s.recipient_user_id = ? " +
      "ORDER BY s.created_at DESC"
    ).bind(user.id, user.id).all();
    return response(request, env, { shares: result.results });
  }

  if (url.pathname === "/shares" && request.method === "POST") {
    const body = await readJson<{
      deviceId?: string;
      recipientEmail?: string;
      canLive?: boolean;
      canHistory?: boolean;
    }>(request);
    if (!body?.deviceId || !body.recipientEmail) {
      return failure(request, env, "Cần chọn thiết bị và email người nhận");
    }
    if (!(await isDeviceOwner(env, user.id, body.deviceId))) {
      return failure(request, env, "Chỉ chủ thiết bị được tạo quyền chia sẻ", 403);
    }

    const recipient = await env.DB.prepare(
      "SELECT id FROM users WHERE email = ? COLLATE NOCASE"
    ).bind(body.recipientEmail.trim().toLowerCase()).first<{ id: string }>();

    if (!recipient) return failure(request, env, "Người nhận chưa có tài khoản GPS-LIO", 404);
    if (recipient.id === user.id) return failure(request, env, "Không thể chia sẻ cho chính mình");

    const now = Date.now();
    const shareId = crypto.randomUUID();
    await env.DB.prepare(
      "INSERT INTO shares (id, device_id, owner_user_id, recipient_user_id, can_live, can_history, status, created_at) " +
      "VALUES (?, ?, ?, ?, ?, ?, 'pending', ?) " +
      "ON CONFLICT(device_id, recipient_user_id) DO UPDATE SET " +
      "can_live = excluded.can_live, can_history = excluded.can_history, " +
      "status = 'pending', created_at = excluded.created_at, accepted_at = NULL, revoked_at = NULL"
    ).bind(
      shareId,
      body.deviceId,
      user.id,
      recipient.id,
      body.canLive === false ? 0 : 1,
      body.canHistory === false ? 0 : 1,
      now
    ).run();

    const stored = await env.DB.prepare(
      "SELECT id FROM shares WHERE device_id = ? AND recipient_user_id = ?"
    ).bind(body.deviceId, recipient.id).first<{ id: string }>();

    await notifyUser(
      env,
      recipient.id,
      "share_invitation",
      "Lời mời chia sẻ vị trí",
      user.email + " muốn chia sẻ vị trí thiết bị với bạn",
      { shareId: stored?.id || shareId, deviceId: body.deviceId }
    );

    return response(request, env, { shareId: stored?.id || shareId, status: "pending" }, 201);
  }

  const acceptMatch = url.pathname.match(/^\/shares\/([^/]+)\/accept$/);
  if (acceptMatch && request.method === "POST") {
    const shareId = decodeURIComponent(acceptMatch[1]);
    const share = await env.DB.prepare(
      "SELECT id, recipient_user_id, owner_user_id, device_id, status FROM shares WHERE id = ?"
    ).bind(shareId).first<{
      id: string;
      recipient_user_id: string;
      owner_user_id: string;
      device_id: string;
      status: string;
    }>();

    if (!share || share.recipient_user_id !== user.id) {
      return failure(request, env, "Không tìm thấy lời mời chia sẻ", 404);
    }
    if (share.status !== "pending") return failure(request, env, "Lời mời không còn ở trạng thái chờ", 409);

    await env.DB.prepare(
      "UPDATE shares SET status = 'accepted', accepted_at = ? WHERE id = ?"
    ).bind(Date.now(), shareId).run();
    await notifyUser(
      env,
      share.owner_user_id,
      "share_accepted",
      "Đã chấp nhận chia sẻ",
      user.email + " đã chấp nhận xem vị trí được chia sẻ",
      { shareId, deviceId: share.device_id }
    );
    return response(request, env, { id: shareId, status: "accepted" });
  }

  const revokeMatch = url.pathname.match(/^\/shares\/([^/]+)$/);
  if (revokeMatch && request.method === "DELETE") {
    const shareId = decodeURIComponent(revokeMatch[1]);
    const share = await env.DB.prepare(
      "SELECT id, owner_user_id, recipient_user_id, device_id FROM shares WHERE id = ?"
    ).bind(shareId).first<{
      id: string;
      owner_user_id: string;
      recipient_user_id: string;
      device_id: string;
    }>();

    if (!share || (share.owner_user_id !== user.id && share.recipient_user_id !== user.id)) {
      return failure(request, env, "Không có quyền ngừng chia sẻ này", 403);
    }

    await env.DB.prepare(
      "UPDATE shares SET status = 'revoked', revoked_at = ? WHERE id = ?"
    ).bind(Date.now(), shareId).run();

    const otherUserId = share.owner_user_id === user.id
      ? share.recipient_user_id
      : share.owner_user_id;
    await notifyUser(
      env,
      otherUserId,
      "share_revoked",
      "Quyền chia sẻ đã thay đổi",
      "Một bên đã dừng chia sẻ vị trí thiết bị",
      { shareId, deviceId: share.device_id }
    );

    const room = env.LIVE_ROOMS.get(env.LIVE_ROOMS.idFromName(share.device_id));
    const closeUrl = new URL("https://live.internal/close");
    closeUrl.searchParams.set("userId", share.recipient_user_id);
    await room.fetch(closeUrl.toString(), { method: "POST" });
    return response(request, env, { id: shareId, status: "revoked" });
  }

  return null;
}

async function handleGeofences(
  request: Request,
  env: Env,
  user: AuthUser,
  url: URL
): Promise<Response | null> {
  if (url.pathname === "/geofences" && request.method === "GET") {
    const result = await env.DB.prepare(
      "SELECT id, device_id, name, latitude, longitude, radius_meters, enabled, created_at, updated_at " +
      "FROM geofences WHERE owner_user_id = ? ORDER BY created_at DESC"
    ).bind(user.id).all();
    return response(request, env, { geofences: result.results });
  }

  if (url.pathname === "/geofences" && request.method === "POST") {
    const body = await readJson<{
      deviceId?: string;
      name?: string;
      latitude?: number;
      longitude?: number;
      radiusMeters?: number;
      enabled?: boolean;
    }>(request);

    if (!body?.deviceId || !body.name?.trim() ||
        !validCoordinate(body.latitude, body.longitude)) {
      return failure(request, env, "Thông tin vùng địa lý không hợp lệ");
    }
    const radius = body.radiusMeters ?? 200;
    if (!Number.isFinite(radius) || radius < 50 || radius > 50000) {
      return failure(request, env, "Bán kính phải từ 50 m đến 50 km");
    }
    if (!(await isDeviceOwner(env, user.id, body.deviceId))) {
      return failure(request, env, "Chỉ chủ thiết bị được quản lý vùng địa lý", 403);
    }

    const id = crypto.randomUUID();
    const now = Date.now();
    await env.DB.prepare(
      "INSERT INTO geofences (id, device_id, owner_user_id, name, latitude, longitude, radius_meters, enabled, created_at, updated_at) " +
      "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)"
    ).bind(
      id,
      body.deviceId,
      user.id,
      body.name.trim(),
      body.latitude,
      body.longitude,
      radius,
      body.enabled === false ? 0 : 1,
      now,
      now
    ).run();

    return response(request, env, { id, radiusMeters: radius }, 201);
  }

  const deleteMatch = url.pathname.match(/^\/geofences\/([^/]+)$/);
  if (deleteMatch && request.method === "DELETE") {
    const id = decodeURIComponent(deleteMatch[1]);
    const result = await env.DB.prepare(
      "DELETE FROM geofences WHERE id = ? AND owner_user_id = ?"
    ).bind(id, user.id).run();
    if (!result.meta.changes) return failure(request, env, "Không tìm thấy vùng địa lý", 404);
    return response(request, env, { deleted: true });
  }

  return null;
}

async function routeWebSocket(
  request: Request,
  env: Env,
  user: AuthUser,
  url: URL
): Promise<Response | null> {
  const match = url.pathname.match(/^\/live\/([^/]+)$/);
  if (!match || request.method !== "GET") return null;

  const deviceId = decodeURIComponent(match[1]);
  if (!(await canAccessDevice(env, user.id, deviceId, "live"))) {
    return failure(request, env, "Không có quyền xem trực tiếp", 403);
  }
  if (request.headers.get("Upgrade")?.toLowerCase() !== "websocket") {
    return failure(request, env, "WebSocket upgrade required", 426);
  }

  const room = env.LIVE_ROOMS.get(env.LIVE_ROOMS.idFromName(deviceId));
  const connectUrl = new URL("https://live.internal/connect");
  connectUrl.searchParams.set("userId", user.id);
  return room.fetch(new Request(connectUrl.toString(), request));
}

export class LiveRoom extends DurableObject<Env> {
  async fetch(request: Request): Promise<Response> {
    const url = new URL(request.url);

    if (url.pathname === "/publish" && request.method === "POST") {
      const payload = await request.text();
      for (const socket of this.ctx.getWebSockets()) {
        try {
          socket.send(payload);
        } catch {
          socket.close(1011, "Không thể gửi dữ liệu");
        }
      }
      return new Response("ok");
    }

    if (url.pathname === "/close" && request.method === "POST") {
      const userId = url.searchParams.get("userId");
      if (!userId) return new Response("Missing userId", { status: 400 });
      for (const socket of this.ctx.getWebSockets(userId)) {
        try {
          socket.close(1000, "Quyền chia sẻ đã bị thu hồi");
        } catch {
          // Socket có thể đã đóng.
        }
      }
      return new Response("closed");
    }

    if (
      url.pathname !== "/connect" ||
      request.headers.get("Upgrade")?.toLowerCase() !== "websocket"
    ) {
      return new Response("WebSocket upgrade required", { status: 426 });
    }

    const userId = url.searchParams.get("userId");
    if (!userId || userId.length > 128) {
      return new Response("Missing user identity", { status: 400 });
    }

    const pair = new WebSocketPair();
    const client = pair[0];
    const server = pair[1];
    this.ctx.acceptWebSocket(server, [userId]);

    return new Response(null, {
      status: 101,
      webSocket: client
    });
  }

  async webSocketMessage(socket: WebSocket, message: string | ArrayBuffer): Promise<void> {
    if (message === "ping") {
      socket.send("pong");
      return;
    }
    socket.close(1008, "Kênh vị trí chỉ nhận dữ liệu từ máy chủ");
  }

  async webSocketClose(
    socket: WebSocket,
    code: number,
    reason: string
  ): Promise<void> {
    if (code >= 1000 && code < 5000 && ![1004, 1005, 1006, 1015].includes(code)) {
      socket.close(code, reason);
    } else {
      socket.close();
    }
  }
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);

    const origin = request.headers.get("origin");
    if (origin && (!env.ALLOWED_ORIGIN || origin !== env.ALLOWED_ORIGIN)) {
      return failure(request, env, "Nguồn truy cập không được phép", 403);
    }

    if (request.method === "OPTIONS") {
      const headers = new Headers({
        "access-control-allow-headers": "authorization, content-type",
        "access-control-allow-methods": "GET, POST, DELETE, OPTIONS",
        "access-control-max-age": "600",
        "vary": "Origin"
      });
      if (origin && env.ALLOWED_ORIGIN && origin === env.ALLOWED_ORIGIN) {
        headers.set("access-control-allow-origin", origin);
      }
      return new Response(null, { status: 204, headers });
    }

    if (url.pathname === "/health" && request.method === "GET") {
      return response(request, env, { ok: true, service: "gps-lio-api" });
    }

    if (url.pathname === "/api/app-update-policy" && request.method === "GET") {
      const row = await env.DB.prepare(
        "SELECT mandatory, required_version, announced_manifest_json, updated_at FROM app_update_policy WHERE id = 1"
      ).first<{ mandatory: number; required_version: string | null; announced_manifest_json: string | null; updated_at: number }>();
      let announcedManifest: Record<string, unknown> | null = null;
      if (typeof row?.announced_manifest_json === "string" && row.announced_manifest_json.trim()) {
        try {
          const parsed: unknown = JSON.parse(row.announced_manifest_json);
          if (parsed && typeof parsed === "object" && !Array.isArray(parsed)) announcedManifest = parsed as Record<string, unknown>;
        } catch { announcedManifest = null; }
      }
      return response(request, env, {
        mandatory: false,
        requiredVersion: typeof row?.required_version === "string" ? row.required_version : null,
        announcedManifest,
        updatedAt: Number(row?.updated_at || 0)
      });
    }
    if (url.pathname === "/auth/challenge" && request.method === "POST") {
      if (!env.GOOGLE_CLIENT_ID || env.GOOGLE_CLIENT_ID.startsWith("REPLACE_")) {
        return failure(request, env, "Máy chủ chưa cấu hình Google OAuth an toàn", 503);
      }
      return createAuthChallenge(request, env);
    }

    if (url.pathname === "/auth/google" && request.method === "POST") {
      if (!env.GOOGLE_CLIENT_ID || env.GOOGLE_CLIENT_ID.startsWith("REPLACE_")) {
        return failure(request, env, "Máy chủ chưa cấu hình Google OAuth", 503);
      }
      const loginLimit = await enforceRateLimit(
        env.AUTH_LOGIN_LIMITER,
        "ip:" + (request.headers.get("CF-Connecting-IP") || "unknown"),
        env
      );
      if (loginLimit === "unavailable") {
        return failure(request, env, "Bộ giới hạn đăng nhập chưa sẵn sàng", 503);
      }
      if (loginLimit === "blocked") {
        return failure(request, env, "Quá nhiều lần đăng nhập. Vui lòng thử lại sau.", 429);
      }
      const result = await googleLogin(request, env);
      if (result instanceof Response) return result;
      return response(request, env, {
        token: result.token,
        user: result.user
      });
    }

    if (!env.GOOGLE_CLIENT_ID || env.GOOGLE_CLIENT_ID.startsWith("REPLACE_")) {
      return failure(request, env, "Máy chủ chưa được cấu hình Google OAuth", 503);
    }

    if (url.pathname === "/auth/logout" && request.method === "POST") {
      const header = request.headers.get("authorization") || "";
      const match = header.match(/^Bearer ([A-Za-z0-9_-]{40,100})$/);
      if (match) {
        await env.DB.prepare(
          "UPDATE sessions SET revoked_at = ? WHERE token_hash = ? AND revoked_at IS NULL"
        ).bind(Math.floor(Date.now() / 1000), await sha256Hex(match[1])).run();
      }
      return response(request, env, { loggedOut: true });
    }

    const user = await authenticate(request, env);
    if (!user) return failure(request, env, "Phiên đăng nhập không hợp lệ hoặc đã bị thu hồi", 401);

    const userLimit = await enforceRateLimit(env.USER_API_LIMITER, "user:" + user.id, env);
    if (userLimit === "unavailable") {
      return failure(request, env, "Bộ giới hạn API chưa sẵn sàng", 503);
    }
    if (userLimit === "blocked") {
      return failure(request, env, "Bạn đang gửi quá nhiều yêu cầu. Vui lòng thử lại sau.", 429);
    }

    if (url.pathname === "/me" && request.method === "GET") {
      return response(request, env, { user });
    }

    const handlers = [
      handleDevices(request, env, user, url),
      handleLiveOverview(request, env, user, url),
      handleLocationRoutes(request, env, user, url),
      handleShares(request, env, user, url),
      handleGeofences(request, env, user, url),
      handleNotifications(request, env, user, url),
      handleGroups(request, env, user, url),
      handleAdmin(request, env, user, url),
      routeWebSocket(request, env, user, url)
    ];

    for (const pending of handlers) {
      const result = await pending;
      if (result) return result;
    }

    return failure(request, env, "Không tìm thấy API", 404);
  },

  async scheduled(
    controller: ScheduledController,
    env: Env,
    ctx: ExecutionContext
  ): Promise<void> {
    ctx.waitUntil(notifyOfflineDevices(env));
  }
};
