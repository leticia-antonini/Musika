import type { DB } from "../db/index.ts";

export type Role = "admin" | "user";

export interface User {
  id: number;
  username: string;
  role: Role;
  createdAt: number;
}

const USERNAME_RE = /^[a-zA-Z0-9._-]{3,32}$/;
export const MIN_PASSWORD_LENGTH = 8;

export class UserError extends Error {}

export function validateCredentials(username: string, password: string) {
  if (!USERNAME_RE.test(username)) {
    throw new UserError("Nome de usuário deve ter 3 a 32 caracteres: letras, números, ponto, hífen ou _.");
  }
  if (password.length < MIN_PASSWORD_LENGTH) {
    throw new UserError(`A senha deve ter pelo menos ${MIN_PASSWORD_LENGTH} caracteres.`);
  }
}

export async function createUser(db: DB, username: string, password: string, role: Role): Promise<User> {
  validateCredentials(username, password);
  if (findUserByUsername(db, username)) throw new UserError("Já existe um usuário com esse nome.");
  const hash = await Bun.password.hash(password);
  return db
    .query<User, { username: string; hash: string; role: Role; now: number }>(
      `INSERT INTO users (username, password_hash, role, created_at)
       VALUES ($username, $hash, $role, $now)
       RETURNING id, username, role, created_at AS createdAt`,
    )
    .get({ username, hash, role, now: Date.now() }) as User;
}

export function findUserByUsername(db: DB, username: string): User | null {
  return db
    .query<User, { username: string }>(
      "SELECT id, username, role, created_at AS createdAt FROM users WHERE username = $username",
    )
    .get({ username });
}

export function getUser(db: DB, id: number): User | null {
  return db
    .query<User, { id: number }>("SELECT id, username, role, created_at AS createdAt FROM users WHERE id = $id")
    .get({ id });
}

export function listUsers(db: DB): User[] {
  return db.query<User, []>("SELECT id, username, role, created_at AS createdAt FROM users ORDER BY username").all();
}

export async function verifyPassword(db: DB, username: string, password: string): Promise<User | null> {
  const row = db
    .query<User & { password_hash: string }, { username: string }>(
      "SELECT id, username, role, created_at AS createdAt, password_hash FROM users WHERE username = $username",
    )
    .get({ username });
  if (!row) {
    // Mesmo custo de tempo para usuário inexistente, para não vazar quais nomes existem.
    await Bun.password.verify(password, DUMMY_HASH);
    return null;
  }
  if (!(await Bun.password.verify(password, row.password_hash))) return null;
  const { password_hash: _, ...user } = row;
  return user;
}

const DUMMY_HASH = await Bun.password.hash("musika-dummy-password");

export async function setPassword(db: DB, userId: number, password: string) {
  if (password.length < MIN_PASSWORD_LENGTH) {
    throw new UserError(`A senha deve ter pelo menos ${MIN_PASSWORD_LENGTH} caracteres.`);
  }
  const hash = await Bun.password.hash(password);
  db.query("UPDATE users SET password_hash = $hash WHERE id = $id").run({ hash, id: userId });
  // Trocar a senha encerra todas as sessões abertas dessa conta.
  db.query("DELETE FROM sessions WHERE user_id = $id").run({ id: userId });
}

function adminCount(db: DB): number {
  return db.query<{ n: number }, []>("SELECT COUNT(*) AS n FROM users WHERE role = 'admin'").get()?.n ?? 0;
}

export function setRole(db: DB, userId: number, role: Role) {
  const user = getUser(db, userId);
  if (!user) throw new UserError("Usuário não encontrado.");
  if (user.role === "admin" && role !== "admin" && adminCount(db) <= 1) {
    throw new UserError("É preciso manter pelo menos um administrador.");
  }
  db.query("UPDATE users SET role = $role WHERE id = $id").run({ role, id: userId });
}

export function deleteUser(db: DB, userId: number) {
  const user = getUser(db, userId);
  if (!user) throw new UserError("Usuário não encontrado.");
  if (user.role === "admin" && adminCount(db) <= 1) {
    throw new UserError("Não é possível remover o último administrador.");
  }
  db.query("DELETE FROM users WHERE id = $id").run({ id: userId });
}

export function userCount(db: DB): number {
  return db.query<{ n: number }, []>("SELECT COUNT(*) AS n FROM users").get()?.n ?? 0;
}
