import { Database } from "bun:sqlite";
import { mkdirSync } from "node:fs";
import { dirname } from "node:path";
import { migrations } from "./migrations.ts";

export type DB = Database;

/** Abre (ou cria) o banco SQLite e aplica as migrações pendentes. Use ":memory:" nos testes. */
export function openDatabase(file: string): DB {
  if (file !== ":memory:") mkdirSync(dirname(file), { recursive: true });
  const db = new Database(file, { create: true, strict: true });
  db.run("PRAGMA journal_mode = WAL");
  db.run("PRAGMA foreign_keys = ON");
  db.run("PRAGMA busy_timeout = 5000");
  migrate(db);
  return db;
}

function migrate(db: DB) {
  const row = db.query<{ user_version: number }, []>("PRAGMA user_version").get();
  const current = row?.user_version ?? 0;
  for (let i = current; i < migrations.length; i++) {
    db.transaction(() => {
      const migration = migrations[i] as string | ((db: DB) => void);
      if (typeof migration === "string") db.run(migration);
      else migration(db);
      db.run(`PRAGMA user_version = ${i + 1}`);
    })();
  }
}
