/** "v1.2.3-beta" → [1, 2, 3]; `null` se não for versão. */
export function parseVersion(raw: string): number[] | null {
  const core = raw.trim().replace(/^[vV]/, "").split(/[-+]/)[0] ?? "";
  const parts = core.split(".").map((p) => (/^\d+$/.test(p) ? Number(p) : NaN));
  if (parts.length === 0 || parts.some(Number.isNaN)) return null;
  return parts;
}

/** `true` se `candidate` for estritamente mais nova que `current`. */
export function isNewer(candidate: string, current: string): boolean {
  const a = parseVersion(candidate);
  if (!a) return false;
  const b = parseVersion(current);
  if (!b) return true;
  for (let i = 0; i < Math.max(a.length, b.length); i++) {
    const x = a[i] ?? 0;
    const y = b[i] ?? 0;
    if (x !== y) return x > y;
  }
  return false;
}
