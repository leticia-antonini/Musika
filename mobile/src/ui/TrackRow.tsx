import {
  Box,
  DropdownMenu,
  DropdownMenuItem,
  Icon,
  IconButton,
  ListItem,
  Row,
  Text,
  useMaterialColors,
} from "@expo/ui/jetpack-compose";
import { background, clickable, clip, matchParentSize, Shapes, size } from "@expo/ui/jetpack-compose/modifiers";
import { memo, useState } from "react";

import type { Track } from "@/api/types";
import { useStore } from "@/lib/store";
import { formatDuration } from "@/lib/format";
import { addToQueue, playerStore, playNext } from "@/player/player";
import { favoritesStore, toggleFavorite } from "@/state/favorites";
import { openNowPlaying, showMessage } from "@/ui/chrome";
import { AppIcon, Cover } from "@/ui/components";
import { askAddToPlaylist } from "@/ui/dialogs";
import { type IconName, Icons } from "@/ui/icons";
import { touchOrigin } from "@/ui/motion";

type Props = {
  track: Track;
  onPress: () => void;
  /** Mostra o número da faixa no lugar da capa (tela de álbum). */
  showTrackNo?: boolean;
  /** Ações extras no fim do menu (ex.: remover da playlist). */
  extraMenu?: { label: string; icon: IconName; onClick: () => void }[];
};

function MenuItem({ label, icon, onClick }: { label: string; icon: IconName; onClick: () => void }) {
  return (
    <DropdownMenuItem onClick={onClick}>
      <DropdownMenuItem.LeadingIcon>
        <Icon source={Icons[icon]} size={24} />
      </DropdownMenuItem.LeadingIcon>
      <DropdownMenuItem.Text>
        <Text>{label}</Text>
      </DropdownMenuItem.Text>
    </DropdownMenuItem>
  );
}

/**
 * Linha de faixa de todas as listas: capa, título, artista, coração e menu. Cada linha lê só se
 * ela é a atual e se é favorita, então tocar outra música re-renderiza duas linhas, não a lista.
 */
/**
 * Tocar numa faixa toca e abre "Tocando agora", que cresce a partir da capa da linha (o Compose não
 * diz onde a linha está; a altura vem do toque e a capa fica sempre a 16dp da borda).
 */
function openFromRow(onPress: () => void) {
  onPress();
  const touch = touchOrigin(ROW_COVER);
  openNowPlaying(touch ? { ...touch, x: 16 } : null);
}

const ROW_COVER = 52;

export const TrackRow = memo(function TrackRow({ track, onPress, showTrackNo, extraMenu }: Props) {
  const colors = useMaterialColors();
  const isCurrent = useStore(playerStore, (s) => s.queue[s.index]?.id === track.id);
  const isFavorite = useStore(favoritesStore, (s) => s.has(track.id));
  // Linhas são recicladas entre itens: o menu guarda a faixa em que foi aberto.
  const [menuFor, setMenuFor] = useState<number | null>(null);
  const menu = menuFor === track.id;
  const setMenu = (open: boolean) => setMenuFor(open ? track.id : null);

  const close = (fn: () => void) => () => {
    setMenu(false);
    fn();
  };

  return (
    <ListItem colors={{ containerColor: "transparent" }} modifiers={[clickable(() => openFromRow(onPress))]}>
      <ListItem.LeadingContent>
        {showTrackNo ? (
          <Box contentAlignment="center" modifiers={[size(52, 52)]}>
            {isCurrent ? (
              <AppIcon name="graphicEq" tint={colors.primary} />
            ) : (
              <Text style={{ typography: "titleMedium" }} color={colors.onSurfaceVariant}>
                {track.trackNo ? String(track.trackNo) : "–"}
              </Text>
            )}
          </Box>
        ) : (
          <Box contentAlignment="center">
            <Cover coverId={track.coverId} size={52} radius={10} />
            {isCurrent ? (
              <Box
                contentAlignment="center"
                modifiers={[matchParentSize(), clip(Shapes.RoundedCorner(10)), background("#00000099")]}
              >
                <AppIcon name="graphicEq" tint="#FFFFFF" />
              </Box>
            ) : null}
          </Box>
        )}
      </ListItem.LeadingContent>
      <ListItem.HeadlineContent>
        <Text maxLines={1} overflow="ellipsis" color={isCurrent ? colors.primary : undefined}>
          {track.title}
        </Text>
      </ListItem.HeadlineContent>
      <ListItem.SupportingContent>
        <Text maxLines={1} overflow="ellipsis">
          {`${track.artistName} · ${formatDuration(track.duration)}`}
        </Text>
      </ListItem.SupportingContent>
      <ListItem.TrailingContent>
        <Row>
          <IconButton
            onClick={() =>
              void toggleFavorite(track.id).then((ok) => ok || showMessage("Não foi possível salvar o favorito."))
            }
          >
            <Icon
              source={isFavorite ? Icons.favoriteFill : Icons.favorite}
              size={24}
              tint={isFavorite ? colors.primary : colors.onSurfaceVariant}
              contentDescription={isFavorite ? "Tirar das favoritas" : "Favoritar"}
            />
          </IconButton>
          <DropdownMenu expanded={menu} onDismissRequest={() => setMenu(false)}>
            <DropdownMenu.Trigger>
              <IconButton onClick={() => setMenu(true)}>
                <Icon source={Icons.moreVert} size={24} contentDescription="Mais opções" />
              </IconButton>
            </DropdownMenu.Trigger>
            <DropdownMenu.Items>
              <MenuItem
                label="Tocar a seguir"
                icon="skipNext"
                onClick={close(() => {
                  playNext(track);
                  showMessage("Toca a seguir.");
                })}
              />
              <MenuItem
                label="Adicionar à fila"
                icon="queueMusic"
                onClick={close(() => {
                  addToQueue(track);
                  showMessage("Adicionada à fila.");
                })}
              />
              <MenuItem
                label="Adicionar à playlist"
                icon="playlistAdd"
                onClick={close(() => askAddToPlaylist([track.id]))}
              />
              {extraMenu?.map((m) => (
                <MenuItem key={m.label} label={m.label} icon={m.icon} onClick={close(m.onClick)} />
              ))}
            </DropdownMenu.Items>
          </DropdownMenu>
        </Row>
      </ListItem.TrailingContent>
    </ListItem>
  );
});
