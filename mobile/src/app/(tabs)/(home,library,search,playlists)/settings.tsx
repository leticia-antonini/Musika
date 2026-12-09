import {
  Card,
  Column,
  isDynamicColorAvailable,
  ListItem,
  SegmentedButton,
  SingleChoiceSegmentedButtonRow,
  Spacer,
  Switch,
  Text,
  useMaterialColors,
} from "@expo/ui/jetpack-compose";
import { clickable, fillMaxWidth, height, padding } from "@expo/ui/jetpack-compose/modifiers";
import type { ReactNode } from "react";

import {
  bundleDescription,
  checkForUpdates,
  installApk,
  installedVersion,
  restartWithUpdate,
  type UpdateState,
  useUpdateState,
} from "@/lib/updates";
import { logout, useSession } from "@/state/session";
import { type ThemeMode, updateSettings, useSettings } from "@/state/settings";
import { showMessage } from "@/ui/chrome";
import { AppIcon, SectionTitle } from "@/ui/components";
import { DetailScreen } from "@/ui/Detail";

const THEMES: { mode: ThemeMode; label: string }[] = [
  { mode: "system", label: "Sistema" },
  { mode: "light", label: "Claro" },
  { mode: "dark", label: "Escuro" },
];

function Group({ children }: { children: ReactNode }) {
  const colors = useMaterialColors();
  return (
    <Card colors={{ containerColor: colors.surfaceContainerLow }} modifiers={[fillMaxWidth(), padding(16, 0, 16, 0)]}>
      <Column modifiers={[fillMaxWidth()]}>{children}</Column>
    </Card>
  );
}

function updateTexts(s: UpdateState): [string, string] {
  const installed = `Versão instalada: ${installedVersion}`;
  switch (s.kind) {
    case "idle":
      return ["Buscar atualizações", `${installed} · ${bundleDescription()}`];
    case "checking":
      return ["Buscando atualizações…", installed];
    case "upToDate":
      return ["O app está atualizado", `Versão ${installedVersion}. Toque para buscar de novo.`];
    case "otaReady":
      return ["Atualização baixada", "Toque para reiniciar o app com o código novo."];
    case "downloading":
      return [
        `Baixando ${s.version}…`,
        s.progress === null ? "Baixando o APK" : `${Math.round(s.progress * 100)}%`,
      ];
    case "apkReady":
      return [`Instalar ${s.version}`, "Toque para abrir o instalador e confirmar a atualização."];
    case "failed":
      return ["Não foi possível atualizar", `${s.message} Toque para tentar de novo.`];
  }
}

function UpdateItem() {
  const s = useUpdateState();
  const [title, subtitle] = updateTexts(s);
  const onClick = () => {
    if (s.kind === "otaReady") void restartWithUpdate();
    else if (s.kind === "apkReady")
      installApk(s.uri).catch(() => showMessage("Não foi possível abrir o instalador."));
    else void checkForUpdates();
  };
  return (
    <ListItem colors={{ containerColor: "transparent" }} modifiers={[clickable(onClick)]}>
      <ListItem.LeadingContent>
        <AppIcon name="systemUpdate" />
      </ListItem.LeadingContent>
      <ListItem.HeadlineContent>
        <Text>{title}</Text>
      </ListItem.HeadlineContent>
      <ListItem.SupportingContent>
        <Text>{subtitle}</Text>
      </ListItem.SupportingContent>
    </ListItem>
  );
}

export default function SettingsScreen() {
  const settings = useSettings();
  const session = useSession();
  const user = session.status === "signedIn" ? session.user : null;
  const server = session.status === "signedIn" ? session.serverUrl : "";
  return (
    <DetailScreen title="Configurações">
      <SectionTitle>Tema</SectionTitle>
      <Group>
        <SingleChoiceSegmentedButtonRow modifiers={[fillMaxWidth(), padding(16, 16, 16, 8)]}>
          {THEMES.map((t) => (
            <SegmentedButton
              key={t.mode}
              selected={settings.themeMode === t.mode}
              onClick={() => updateSettings({ themeMode: t.mode })}
            >
              <SegmentedButton.Label>
                <Text>{t.label}</Text>
              </SegmentedButton.Label>
            </SegmentedButton>
          ))}
        </SingleChoiceSegmentedButtonRow>
        {isDynamicColorAvailable ? (
          <ListItem
            colors={{ containerColor: "transparent" }}
            modifiers={[clickable(() => updateSettings({ dynamicColor: !settings.dynamicColor }))]}
          >
            <ListItem.HeadlineContent>
              <Text>Cores do papel de parede</Text>
            </ListItem.HeadlineContent>
            <ListItem.SupportingContent>
              <Text>Usa as cores dinâmicas do Android (Material You).</Text>
            </ListItem.SupportingContent>
            <ListItem.TrailingContent>
              <Switch
                value={settings.dynamicColor}
                onCheckedChange={(dynamicColor) => updateSettings({ dynamicColor })}
              />
            </ListItem.TrailingContent>
          </ListItem>
        ) : null}
      </Group>

      <SectionTitle>Atualizações</SectionTitle>
      <Group>
        <UpdateItem />
      </Group>

      <SectionTitle>Conta</SectionTitle>
      <Group>
        <ListItem colors={{ containerColor: "transparent" }}>
          <ListItem.LeadingContent>
            <AppIcon name="person" />
          </ListItem.LeadingContent>
          <ListItem.HeadlineContent>
            <Text maxLines={1} overflow="ellipsis">
              {user ? `${user.username}${user.role === "admin" ? " (admin)" : ""}` : ""}
            </Text>
          </ListItem.HeadlineContent>
          <ListItem.SupportingContent>
            <Text maxLines={1} overflow="ellipsis">
              {server}
            </Text>
          </ListItem.SupportingContent>
        </ListItem>
        <Spacer modifiers={[height(8)]} />
        <ListItem colors={{ containerColor: "transparent" }} modifiers={[clickable(() => void logout())]}>
          <ListItem.LeadingContent>
            <AppIcon name="logout" />
          </ListItem.LeadingContent>
          <ListItem.HeadlineContent>
            <Text>Sair</Text>
          </ListItem.HeadlineContent>
        </ListItem>
      </Group>
    </DetailScreen>
  );
}
