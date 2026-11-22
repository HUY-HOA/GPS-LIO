import { DurableObject } from "cloudflare:workers";
import { createRemoteJWKSet, jwtVerify, SignJWT } from "jose";

interface Env {
  DB: D1Database;
  LIVE_ROOMS: DurableObjectNamespace<LiveRoom>;
  GOOGLE_CLIENT_ID: string;
  SESSION_SECRET: string;
  ALLOWED_ORIGIN?: string;
}

interface AuthUser {
  id: string;
  email: string;
  display_name: string;
  role: "user" | "admin";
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
  capturedAt: number;
}

const GOOGLE_JWKS = createRemoteJWKSet(
  new URL("https://www.googleapis.com/oauth2/v3/certs")
);

const ADMIN_EMAIL = "phunghuyhoahaikba@gmail.com";
const MAX_BATCH_SIZE = 100;
const MAX_HISTORY_PAGE = 500;

function response(
  request: Request,
  env: Env,
  data: unknown,
  status = 200
): Response {
  const origin = env.ALLOWED_ORIGIN || "*";
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      "content-type": "application/json; charset=utf-8",
      "cache-control": "no-store",
      "access-control-allow-origin": origin,
      "access-control-allow-headers": "authorization, content-type",
      "access-control-allow-methods": "GET, POST, DELETE, OPTIONS",
      "vary": "Origin"
    }
  });
}

function failure(request: Request, env: Env, message: string, status = 400) {
  return response(request, env, { error: message }, status);
}

async function readJson<T>(request: Request): Promise<T | null> {
  try {
    return (await request.json()) as T;
  } catch {
    return null;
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

async function authenticate(request: Request, env: Env): Promise<AuthUser | null> {
  const header = request.headers.get("authorization") || "";
  if (!header.startsWith("Bearer ")) return null;

  try {
    const token = header.slice(7);
    const verified = await jwtVerify(
      token,
      new TextEncoder().encode(env.SESSION_SECRET),
      { issuer: "gps-lio", audience: "gps-lio-app" }
    );
    if (!verified.payload.sub) return null;

    return await env.DB.prepare(
      "SELECT id, email, display_name, role FROM users WHERE id = ?"
    ).bind(verified.payload.sub).first<AuthUser>();
  } catch {
    return null;
  }
}

async function issueSession(user: AuthUser, env: Env): Promise<string> {
  return new SignJWT({ email: user.email, role: user.role })
    .setProtectedHeader({ alg: "HS256", typ: "JWT" })
    .setIssuer("gps-lio")
    .setAudience("gps-lio-app")
    .setSubject(user.id)
    .setIssuedAt()
    .setExpirationTime("7d")
    .sign(new TextEncoder().encode(env.SESSION_SECRET));
}

async function googleLogin(
  request: Request,
  env: Env
): Promise<{ user: AuthUser; token: string } | Response> {
  const body = await readJson<{ idToken?: string }>(request);
  if (!body?.idToken) return failure(request, env, "Thiếu Google ID token", 400);

  try {
    const verified = await jwtVerify(body.idToken, GOOGLE_JWKS, {
      issuer: ["accounts.google.com", "https://accounts.google.com"],
      audience: env.GOOGLE_CLIENT_ID
    });

    const payload = verified.payload;
    const email = typeof payload.email === "string" ? payload.email.toLowerCase() : "";
    const googleSub = typeof payload.sub === "string" ? payload.sub : "";
    const emailVerified = payload.email_verified === true || payload.email_verified === "true";

    if (!email || !googleSub || !emailVerified) {
      return failure(request, env, "Tài khoản Google chưa xác minh email", 401);
    }

    const now = Date.now();
    const displayName = typeof payload.name === "string" ? payload.name : email;
    const role = email === ADMIN_EMAIL ? "admin" : "user";

    await env.DB.prepare(
      "INSERT INTO users (id, google_sub, email, display_name, role, created_at, last_login_at) " +
      "VALUES (?, ?, ?, ?, ?, ?, ?) " +
      "ON CONFLICT(google_sub) DO UPDATE SET email = excluded.email, " +
      "display_name = excluded.display_name, role = excluded.role, last_login_at = excluded.last_login_at"
    ).bind(
      crypto.randomUUID(),
      googleSub,
      email,
      displayName,
      role,
      now,
      now
    ).run();

    const user = await env.DB.prepare(
      "SELECT id, email, display_name, role FROM users WHERE google_sub = ?"
    ).bind(googleSub).first<AuthUser>();

    if (!user) return failure(request, env, "Không tạo được tài khoản", 500);

    return { user, token: await issueSession(user, env) };
  } catch {
    return failure(request, env, "Google ID token không hợp lệ hoặc đã hết hạn", 401);
  }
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
    "SELECT s.device_id FROM shares s WHERE s.device_id = ? " +
    "AND s.recipient_user_id = ? AND s.status = 'accepted' AND s." + column + " = 1 " +
    "LIMIT 1"
  ).bind(deviceId, userId, deviceId, userId).first<{ id: string }>();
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

async function handleDevices(
  request: Request,
  env: Env,
  user: AuthUser,
  url: URL
): Promise<Response | null> {
  if (url.pathname === "/devices" && request.method === "GET") {
    const result = await env.DB.prepare(
      "SELECT DISTINCT d.id, d.name, d.device_model, d.owner_user_id, " +
      "d.created_at, d.last_seen_at " +
      "FROM devices d LEFT JOIN shares s ON s.device_id = d.id " +
      "AND s.recipient_user_id = ? AND s.status = 'accepted' " +
      "WHERE d.owner_user_id = ? OR s.id IS NOT NULL ORDER BY d.last_seen_at DESC"
    ).bind(user.id, user.id).all();
    return response(request, env, { devices: result.results });
  }

  if (url.pathname === "/devices" && request.method === "POST") {
    const body = await readJson<{
      id?: string;
      name?: string;
      deviceModel?: string;
    }>(request);
    if (!body?.name?.trim()) return failure(request, env, "Thiếu tên thiết bị");
    const id = body.id?.trim() || crypto.randomUUID();
    if (id.length > 100) return failure(request, env, "Mã thiết bị quá dài");
    const now = Date.now();

    const existing = await env.DB.prepare(
      "SELECT owner_user_id FROM devices WHERE id = ?"
    ).bind(id).first<{ owner_user_id: string }>();

    if (existing && existing.owner_user_id !== user.id) {
      return failure(request, env, "Mã thiết bị đã thuộc tài khoản khác", 409);
    }

    await env.DB.prepare(
      "INSERT INTO devices (id, owner_user_id, name, device_model, created_at, last_seen_at) " +
      "VALUES (?, ?, ?, ?, ?, ?) " +
      "ON CONFLICT(id) DO UPDATE SET name = excluded.name, " +
      "device_model = excluded.device_model, last_seen_at = excluded.last_seen_at"
    ).bind(id, user.id, body.name.trim(), body.deviceModel || "", now, now).run();

    return response(request, env, { id, ownerUserId: user.id }, 201);
  }

  return null;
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
          "(id, device_id, latitude, longitude, accuracy_meters, speed_meters_per_second, altitude_meters, captured_at, received_at) " +
          "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)"
        ).bind(
          item.id,
          deviceId,
          item.latitude,
          item.longitude,
          item.accuracyMeters ?? null,
          item.speedMetersPerSecond ?? null,
          item.altitudeMeters ?? null,
          Math.trunc(item.capturedAt),
          now
        )
      );
    }

    if (statements.length === 0) return failure(request, env, "Không có điểm vị trí hợp lệ");
    await env.DB.batch(statements);
    await env.DB.prepare(
      "UPDATE devices SET last_seen_at = ? WHERE id = ?"
    ).bind(now, deviceId).run();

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
          "altitude_meters, captured_at FROM locations " +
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

    return response(request, env, { shareId: stored?.id || shareId, status: "pending" }, 201);
  }

  const acceptMatch = url.pathname.match(/^\/shares\/([^/]+)\/accept$/);
  if (acceptMatch && request.method === "POST") {
    const shareId = decodeURIComponent(acceptMatch[1]);
    const share = await env.DB.prepare(
      "SELECT id, recipient_user_id, status FROM shares WHERE id = ?"
    ).bind(shareId).first<{ id: string; recipient_user_id: string; status: string }>();

    if (!share || share.recipient_user_id !== user.id) {
      return failure(request, env, "Không tìm thấy lời mời chia sẻ", 404);
    }
    if (share.status !== "pending") return failure(request, env, "Lời mời không còn ở trạng thái chờ", 409);

    await env.DB.prepare(
      "UPDATE shares SET status = 'accepted', accepted_at = ? WHERE id = ?"
    ).bind(Date.now(), shareId).run();
    return response(request, env, { id: shareId, status: "accepted" });
  }

  const revokeMatch = url.pathname.match(/^\/shares\/([^/]+)$/);
  if (revokeMatch && request.method === "DELETE") {
    const shareId = decodeURIComponent(revokeMatch[1]);
    const share = await env.DB.prepare(
      "SELECT id, owner_user_id, device_id FROM shares WHERE id = ?"
    ).bind(shareId).first<{ id: string; owner_user_id: string; device_id: string }>();

    if (!share || share.owner_user_id !== user.id) {
      return failure(request, env, "Chỉ chủ thiết bị được thu hồi chia sẻ", 403);
    }

    await env.DB.prepare(
      "UPDATE shares SET status = 'revoked', revoked_at = ? WHERE id = ?"
    ).bind(Date.now(), shareId).run();

    const room = env.LIVE_ROOMS.get(env.LIVE_ROOMS.idFromName(share.device_id));
    await room.fetch("https://live.internal/close", { method: "POST" });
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
  return room.fetch(new Request("https://live.internal/connect", request));
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);

    if (request.method === "OPTIONS") {
      return new Response(null, {
        status: 204,
        headers: {
          "access-control-allow-origin": env.ALLOWED_ORIGIN || "*",
          "access-control-allow-headers": "authorization, content-type",
          "access-control-allow-methods": "GET, POST, DELETE, OPTIONS",
          "access-control-max-age": "86400"
        }
      });
    }

    if (url.pathname === "/health" && request.method === "GET") {
      return response(request, env, { ok: true, service: "gps-lio-api" });
    }

    if (url.pathname === "/auth/google" && request.method === "POST") {
      if (!env.SESSION_SECRET || !env.GOOGLE_CLIENT_ID ||
          env.GOOGLE_CLIENT_ID.startsWith("REPLACE_")) {
        return failure(request, env, "Máy chủ chưa cấu hình Google OAuth hoặc session secret", 503);
      }
      const result = await googleLogin(request, env);
      if (result instanceof Response) return result;
      return response(request, env, {
        token: result.token,
        user: result.user
      });
    }

    if (!env.SESSION_SECRET || !env.GOOGLE_CLIENT_ID) {
      return failure(request, env, "Máy chủ chưa được cấu hình OAuth hoặc session secret", 503);
    }

    const user = await authenticate(request, env);
    if (!user) return failure(request, env, "Phiên đăng nhập không hợp lệ hoặc đã hết hạn", 401);

    if (url.pathname === "/me" && request.method === "GET") {
      return response(request, env, { user });
    }

    const handlers = [
      handleDevices(request, env, user, url),
      handleLocationRoutes(request, env, user, url),
      handleShares(request, env, user, url),
      handleGeofences(request, env, user, url),
      routeWebSocket(request, env, user, url)
    ];

    for (const pending of handlers) {
      const result = await pending;
      if (result) return result;
    }

    return failure(request, env, "Không tìm thấy API", 404);
  }
};

export class LiveRoom extends DurableObject<Env> {
  private readonly sockets = new Set<WebSocket>();

  async fetch(request: Request): Promise<Response> {
    const url = new URL(request.url);

    if (url.pathname === "/publish" && request.method === "POST") {
      const payload = await request.text();
      for (const socket of this.sockets) {
        try {
          socket.send(payload);
        } catch {
          this.sockets.delete(socket);
        }
      }
      return new Response("ok");
    }

    if (url.pathname === "/close" && request.method === "POST") {
      for (const socket of this.sockets) {
        try {
          socket.close(1000, "Quyền chia sẻ đã bị thu hồi");
        } catch {
          // Ignore sockets that are already closed.
        }
      }
      this.sockets.clear();
      return new Response("closed");
    }

    if (request.headers.get("Upgrade")?.toLowerCase() !== "websocket") {
      return new Response("WebSocket upgrade required", { status: 426 });
    }

    const pair = new WebSocketPair();
    const client = pair[0];
    const server = pair[1];
    this.ctx.acceptWebSocket(server);

    return new Response(null, {
      status: 101,
      webSocket: client
    });
  }
};
