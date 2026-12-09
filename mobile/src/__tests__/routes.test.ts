import { getRoutes } from "expo-router/build/getRoutes";
import requireContext from "expo-router/build/testing-library/require-context-ponyfill";
import path from "path";

// As transições usam o Reanimated, que precisa do módulo nativo; aqui só importam os nomes.
jest.mock("@/ui/sharedCover", () => ({ flightStore: { get: () => null } }));
jest.mock("@/ui/transitions", () => ({ markNextShared: () => {}, isSharedRoute: () => false }));
// eslint-disable-next-line import/first
import { TABS } from "@/ui/nav";

type Node = { route: string; type: string; children: Node[] };

// Só a árvore de arquivos e o unstable_settings: as telas não são renderizadas.
jest.mock("@/ui/theme", () => ({ useAppColors: () => ({}) }));
// eslint-disable-next-line import/first
import { unstable_settings as SETTINGS } from "../app/(tabs)/(home,library,search,playlists)/_layout";

describe("rotas", () => {
  const ctx = requireContext(path.join(__dirname, "../app"), true, /\.tsx$/);
  const root = getRoutes(ctx as never, { ignoreEntryPoints: true } as never) as unknown as Node;
  const tabs = root.children.find((n) => n.route === "(tabs)");

  it("tem login e as abas", () => {
    expect(root.children.map((n) => n.route)).toEqual(expect.arrayContaining(["login", "(tabs)"]));
    expect(tabs?.children.map((n) => n.route)).toEqual([...TABS]);
  });

  it("cada aba tem a tela inicial do unstable_settings e as telas internas", () => {
    for (const group of tabs?.children ?? []) {
      const name = group.route.slice(1, -1) as keyof typeof SETTINGS;
      const setting = SETTINGS[name];
      const anchor = typeof setting === "object" ? setting.anchor : SETTINGS.anchor;
      const routes = group.children.map((c) => c.route);
      expect(routes).toContain(anchor);
      expect(routes).toEqual(expect.arrayContaining(["album/[id]", "artist/[id]", "playlist/[id]", "folder", "favorites", "settings"]));
    }
  });
});
