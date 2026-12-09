/** Busca todas as páginas de uma listagem paginada (o filtro local precisa da lista inteira). */
export async function fetchAll<T>(page: (limit: number, offset: number) => Promise<T[]>, pageSize = 100): Promise<T[]> {
  const out: T[] = [];
  for (;;) {
    const items = await page(pageSize, out.length);
    out.push(...items);
    if (items.length < pageSize) return out;
  }
}

/** Divide em linhas de `n` (grades montadas numa LazyColumn). */
export function chunk<T>(items: readonly T[], n: number): T[][] {
  const rows: T[][] = [];
  for (let i = 0; i < items.length; i += n) rows.push(items.slice(i, i + n));
  return rows;
}
