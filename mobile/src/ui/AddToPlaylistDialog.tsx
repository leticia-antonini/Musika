import {
  AlertDialog,
  Column,
  ListItem,
  OutlinedTextField,
  Text,
  TextButton,
  useNativeState,
} from "@expo/ui/jetpack-compose";
import { clickable, fillMaxWidth, verticalScroll } from "@expo/ui/jetpack-compose/modifiers";
import { useState } from "react";

import { errorText } from "@/api/client";
import { plural } from "@/lib/format";
import { useStore } from "@/lib/store";
import { useLoadable } from "@/lib/useLoadable";
import { useApi } from "@/state/session";
import { showMessage } from "@/ui/chrome";
import { AppIcon, LoadState } from "@/ui/components";
import { addToPlaylistStore } from "@/ui/dialogs";

/** Diálogo com um campo de nome (criar e renomear playlist). */
export function NameDialog({
  title,
  initial,
  onDismiss,
  onConfirm,
}: {
  title: string;
  initial: string;
  onDismiss: () => void;
  onConfirm: (name: string) => void;
}) {
  const state = useNativeState(initial);
  const [name, setName] = useState(initial);
  return (
    <AlertDialog onDismissRequest={onDismiss}>
      <AlertDialog.Title>
        <Text>{title}</Text>
      </AlertDialog.Title>
      <AlertDialog.Text>
        <OutlinedTextField
          value={state}
          onValueChange={setName}
          singleLine
          autoFocus
          keyboardOptions={{ capitalization: "sentences", imeAction: "done" }}
          keyboardActions={{ onDone: (v) => v.trim() && onConfirm(v.trim()) }}
          modifiers={[fillMaxWidth()]}
        >
          <OutlinedTextField.Label>
            <Text>Nome</Text>
          </OutlinedTextField.Label>
        </OutlinedTextField>
      </AlertDialog.Text>
      <AlertDialog.ConfirmButton>
        <TextButton onClick={() => onConfirm(name.trim())} enabled={!!name.trim()}>
          <Text>Salvar</Text>
        </TextButton>
      </AlertDialog.ConfirmButton>
      <AlertDialog.DismissButton>
        <TextButton onClick={onDismiss}>
          <Text>Cancelar</Text>
        </TextButton>
      </AlertDialog.DismissButton>
    </AlertDialog>
  );
}

function AddToPlaylist({ trackIds }: { trackIds: number[] }) {
  const api = useApi();
  const { state, reload } = useLoadable(() => api.playlists(), [api]);
  const [creating, setCreating] = useState(false);
  const close = () => addToPlaylistStore.set(null);

  const done = async (action: () => Promise<{ name: string }>) => {
    close();
    try {
      const p = await action();
      showMessage(`Adicionada a "${p.name}".`);
    } catch (e) {
      showMessage(errorText(e));
    }
  };

  if (creating) {
    return (
      <NameDialog
        title="Nova playlist"
        initial=""
        onDismiss={() => setCreating(false)}
        onConfirm={(name) => void done(() => api.createPlaylist(name, trackIds))}
      />
    );
  }

  return (
    <AlertDialog onDismissRequest={close}>
      <AlertDialog.Title>
        <Text>Adicionar à playlist</Text>
      </AlertDialog.Title>
      <AlertDialog.Text>
        <Column modifiers={[fillMaxWidth(), verticalScroll()]}>
          <ListItem colors={{ containerColor: "transparent" }} modifiers={[clickable(() => setCreating(true))]}>
            <ListItem.LeadingContent>
              <AppIcon name="add" />
            </ListItem.LeadingContent>
            <ListItem.HeadlineContent>
              <Text>Nova playlist…</Text>
            </ListItem.HeadlineContent>
          </ListItem>
          <LoadState state={state} reload={reload}>
            {(playlists) =>
              playlists.map((p) => (
                <ListItem
                  key={p.id}
                  colors={{ containerColor: "transparent" }}
                  modifiers={[clickable(() => void done(() => api.addToPlaylist(p.id, trackIds)))]}
                >
                  <ListItem.LeadingContent>
                    <AppIcon name="queueMusic" />
                  </ListItem.LeadingContent>
                  <ListItem.HeadlineContent>
                    <Text maxLines={1} overflow="ellipsis">
                      {p.name}
                    </Text>
                  </ListItem.HeadlineContent>
                  <ListItem.SupportingContent>
                    <Text>{plural(p.trackCount, "música", "músicas")}</Text>
                  </ListItem.SupportingContent>
                </ListItem>
              ))
            }
          </LoadState>
        </Column>
      </AlertDialog.Text>
      <AlertDialog.DismissButton>
        <TextButton onClick={close}>
          <Text>Cancelar</Text>
        </TextButton>
      </AlertDialog.DismissButton>
    </AlertDialog>
  );
}

/** Montado uma vez no layout das abas; abre quando alguém chama `askAddToPlaylist`. */
export function AddToPlaylistHost() {
  const trackIds = useStore(addToPlaylistStore);
  return trackIds ? <AddToPlaylist trackIds={trackIds} /> : null;
}
