import type { DB } from "../db/index.ts";
import { getUser, type User } from "./users.ts";

export type SessionKind = "api" | "admin";

const DAY = 24 * 60 * 60 * 1000;
const TTL: Record<SessionKind, number> = { api: 90 * DAY, admin: 7 * DAY };
/** Renova a sessão no máximo uma vez por minuto, para não gravar no banco a cada capa ou trecho de áudio. */
const TOUCH_INTERVAL = 60 * 1000;

function hashToken(token: string): string {
  return new Bun.CryptoHasher("sha256").update(token).digest("hex");
}

/** Cria uma sessão e devolve o token em texto puro. Só o hash fica no banco. */
export function createSession(db: DB, userId: number, kind: SessionKind, deviceName?: string): string {
  const token = Buffer.from(crypto.getRandomValues(new Uint8Array(32))).toString("base64url");
  const now = Date.now();
  db.query(
    `INSERT INTO sessions (token_hash, user_id, kind, device_name, created_at, last_used_at, expires_at)
     VALUES ($hash, $userId, $kind, $deviceName, $now, $now, $expires)`,
  ).run({ hash: hashToken(token), userId, kind, deviceName: deviceName ?? null, now, expires: now + TTL[kind] });
  return token;
}

/** Valida o token e renova a expiração (sessão deslizante). */
export function resolveSession(db: DB, token: string, kind: SessionKind): User | null {
  const hash = hashToken(token);
  const row = db
    .query<{ user_id: number; expires_at: number; last_used_at: number }, { hash: string; kind: SessionKind }>(
      "SELECT user_id, expires_at, last_used_at FROM sessions WHERE token_hash = $hash AND kind = $kind",
    )
    .get({ hash, kind });
  if (!row) return null;
  const now = Date.now();
  if (row.expires_at < now) {
    db.query("DELETE FROM sessions WHERE token_hash = $hash").run({ hash });
    return null;
  }
  if (now - row.last_used_at >= TOUCH_INTERVAL) {
    db.query("UPDATE sessions SET last_used_at = $now, expires_at = $expires WHERE token_hash = $hash").run({
      now,
      expires: now + TTL[kind],
      hash,
    });
  }
  return getUser(db, row.user_id);
}

export function deleteSession(db: DB, token: string) {
  db.query("DELETE FROM sessions WHERE token_hash = $hash").run({ hash: hashToken(token) });
}

export function purgeExpiredSessions(db: DB) {
  db.query("DELETE FROM sessions WHERE expires_at < $now").run({ now: Date.now() });
}
