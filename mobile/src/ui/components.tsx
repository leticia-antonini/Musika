import {
  Box,
  Button,
  Column,
  FilledTonalIconButton,
  Icon,
  IconButton,
  Image,
  LoadingIndicator,
  Row,
  Spacer,
  Text,
  TopAppBar,
  useMaterialColors,
} from "@expo/ui/jetpack-compose";
import {
  alpha,
  background,
  type BuiltinShape,
  clip,
  fillMaxWidth,
  height,
  padding,
  paddingAll,
  Shapes,
  size,
  weight,
} from "@expo/ui/jetpack-compose/modifiers";
import type { ReactNode } from "react";

import { useCover } from "@/lib/covers";
import type { Loadable } from "@/lib/useLoadable";
import { type IconName, Icons } from "@/ui/icons";

export function AppIcon({ name, size: s = 24, tint }: { name: IconName; size?: number; tint?: string }) {
  return <Icon source={Icons[name]} size={s} tint={tint} />;
}

type CoverProps = {
  coverId?: string | null;
  size: number;
  /** Cantos arredondados (dp). Ignorado com `shape`. */
  radius?: number;
  shape?: BuiltinShape;
  placeholderIcon?: IconName;
  /** Invisível (mas ocupando o lugar) enquanto uma cópia voa para cá ou daqui. */
  hidden?: boolean;
};

/**
 * Forma dos artistas (Material 3 Expressive: cada tipo de coisa tem sempre a mesma forma da
 * biblioteca de formas; álbuns e playlists ficam quadrados arredondados).
 */
export const ARTIST_SHAPE = Shapes.Material.Cookie9Sided;

/** Capa baixada com o token; até chegar (ou sem capa), um quadrado com uma nota musical. */
export function Cover({ coverId, size: s, radius = 8, shape, placeholderIcon = "musicNote", hidden }: CoverProps) {
  const uri = useCover(coverId);
  const colors = useMaterialColors();
  const mods = [size(s, s), clip(shape ?? Shapes.RoundedCorner(radius)), alpha(hidden ? 0 : 1)];
  if (uri) return <Image source={{ uri }} contentScale="crop" contentDescription={null} modifiers={mods} />;
  return (
    <Box contentAlignment="center" modifiers={[...mods, background(colors.surfaceContainerHighest)]}>
      <AppIcon name={placeholderIcon} size={Math.max(16, s * 0.4)} tint={colors.onSurfaceVariant} />
    </Box>
  );
}

export function SectionTitle({ children }: { children: string }) {
  return (
    <Text style={{ typography: "titleLarge" }} modifiers={[padding(16, 24, 16, 8)]}>
      {children}
    </Text>
  );
}

/** Botão redondo dos cabeçalhos das abas. */
export function HeaderAction({ icon, label, onClick }: { icon: IconName; label: string; onClick: () => void }) {
  return (
    <FilledTonalIconButton onClick={onClick}>
      <Icon source={Icons[icon]} size={24} contentDescription={label} />
    </FilledTonalIconButton>
  );
}

/** Cabeçalho das abas: título grande, subtítulo e botões redondos à direita. */
export function ScreenHeader({
  title,
  subtitle,
  children,
}: {
  title: string;
  subtitle?: string;
  children?: ReactNode;
}) {
  const colors = useMaterialColors();
  return (
    <Row verticalAlignment="center" modifiers={[fillMaxWidth(), padding(20, 16, 16, 8)]}>
      <Column modifiers={[weight(1)]}>
        <Text style={{ typography: "displaySmall", fontWeight: "600" }} maxLines={1} overflow="ellipsis">
          {title}
        </Text>
        {subtitle ? (
          <Text style={{ typography: "bodyLarge" }} color={colors.onSurfaceVariant}>
            {subtitle}
          </Text>
        ) : null}
      </Column>
      <Row horizontalArrangement={{ spacedBy: 8 }}>{children}</Row>
    </Row>
  );
}

/** Barra de topo das telas internas: voltar, título e ações. */
export function BackBar({ title, onBack, actions }: { title: string; onBack: () => void; actions?: ReactNode }) {
  const colors = useMaterialColors();
  return (
    <TopAppBar colors={{ containerColor: colors.surface }} windowInsets={{ top: 0, bottom: 0, start: 0, end: 0 }}>
      <TopAppBar.NavigationIcon>
        <IconButton onClick={onBack}>
          <Icon source={Icons.arrowBack} size={24} contentDescription="Voltar" />
        </IconButton>
      </TopAppBar.NavigationIcon>
      <TopAppBar.Title>
        <Text maxLines={1} overflow="ellipsis">
          {title}
        </Text>
      </TopAppBar.Title>
      {actions ? <TopAppBar.Actions>{actions}</TopAppBar.Actions> : null}
    </TopAppBar>
  );
}

export function LoadingBlock() {
  return (
    <Box contentAlignment="center" modifiers={[fillMaxWidth(), paddingAll(48)]}>
      <LoadingIndicator />
    </Box>
  );
}

export function MessageBlock({ text, action, onAction }: { text: string; action?: string; onAction?: () => void }) {
  const colors = useMaterialColors();
  return (
    <Column horizontalAlignment="center" modifiers={[fillMaxWidth(), paddingAll(32)]}>
      <Text style={{ typography: "bodyLarge", textAlign: "center" }} color={colors.onSurfaceVariant}>
        {text}
      </Text>
      {action && onAction ? (
        <>
          <Spacer modifiers={[height(16)]} />
          <Button onClick={onAction}>
            <Text>{action}</Text>
          </Button>
        </>
      ) : null}
    </Column>
  );
}

/** Carregando / erro com "Tentar de novo" / conteúdo. */
export function LoadState<T>({
  state,
  reload,
  children,
}: {
  state: Loadable<T>;
  reload: () => void;
  children: (value: T) => ReactNode;
}) {
  if (state.status === "loading") return <LoadingBlock />;
  if (state.status === "error") return <MessageBlock text={state.message} action="Tentar de novo" onAction={reload} />;
  return <>{children(state.value)}</>;
}
