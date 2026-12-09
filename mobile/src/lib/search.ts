/** A partir de quantos itens uma lista ganha o campo de filtro. */
export const SEARCH_MIN_ITEMS = 15;

/** Texto em minúsculas e sem acentos, para o filtro ignorar "é"/"e" e maiúsculas. */
export function searchKey(text: string): string {
  return text.normalize("NFD").replace(/\p{Mn}+/gu, "").toLowerCase();
}

/** Filtra `items` pelos textos que `fields` devolve; consulta vazia devolve a lista inteira. */
export function filterByQuery<T>(items: readonly T[], query: string, fields: (item: T) => (string | null | undefined)[]): T[] {
  const q = searchKey(query.trim());
  if (!q) return items as T[];
  return items.filter((item) => fields(item).some((f) => f != null && searchKey(f).includes(q)));
}

/**
 * Chaves estáveis para listas que podem repetir o mesmo item (fila, playlist): o id seguido de
 * quantas vezes ele já apareceu. Mover ou remover um item mantém a chave dos outros.
 */
export function stableKeys<T>(items: readonly T[], id: (item: T) => string | number): string[] {
  const seen = new Map<string | number, number>();
  return items.map((item) => {
    const key = id(item);
    const n = (seen.get(key) ?? 0) + 1;
    seen.set(key, n);
    return `${key}#${n}`;
  });
}
