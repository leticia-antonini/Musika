import { Icon, IconButton, LazyColumn, ListItem, Row, Text, useMaterialColors } from "@expo/ui/jetpack-compose";
import { clickable, fillMaxSize } from "@expo/ui/jetpack-compose/modifiers";
import { useCallback, useMemo } from "react";

import type { Track } from "@/api/types";
import { stableKeys } from "@/lib/search";
import { moveInQueue, removeFromQueue, skipToQueueItem, usePlayer } from "@/player/player";
import { AppIcon, Cover } from "@/ui/components";
import { Icons } from "@/ui/icons";

type Item = { key: string; track: Track; index: number };

/** Fila: tocar um item pula para ele; setas movem e o X tira da fila (menos a faixa atual). */
export function QueueView() {
  const queue = usePlayer((s) => s.queue);
  const current = usePlayer((s) => s.index);
  const colors = useMaterialColors();
  const items = useMemo<Item[]>(() => {
    const keys = stableKeys(queue, (t) => t.id);
    return queue.map((track, index) => ({ key: keys[index] as string, track, index }));
  }, [queue]);

  const render = useCallback(
    ({ item }: { item: Item }) => {
      const isCurrent = item.index === current;
      return (
        <ListItem colors={{ containerColor: "transparent" }} modifiers={[clickable(() => skipToQueueItem(item.index))]}>
          <ListItem.LeadingContent>
            {isCurrent ? <AppIcon name="graphicEq" tint={colors.primary} /> : <Cover coverId={item.track.coverId} size={44} />}
          </ListItem.LeadingContent>
          <ListItem.HeadlineContent>
            <Text maxLines={1} overflow="ellipsis" color={isCurrent ? colors.primary : undefined}>
              {item.track.title}
            </Text>
          </ListItem.HeadlineContent>
          <ListItem.SupportingContent>
            <Text maxLines={1} overflow="ellipsis">
              {item.track.artistName}
            </Text>
          </ListItem.SupportingContent>
          {isCurrent ? null : (
            <ListItem.TrailingContent>
              <Row>
                <IconButton onClick={() => moveInQueue(item.index, item.index - 1)} enabled={item.index > 0}>
                  <Icon source={Icons.arrowUpward} size={20} contentDescription="Subir" />
                </IconButton>
                <IconButton
                  onClick={() => moveInQueue(item.index, item.index + 1)}
                  enabled={item.index < queue.length - 1}
                >
                  <Icon source={Icons.arrowDownward} size={20} contentDescription="Descer" />
                </IconButton>
                <IconButton onClick={() => removeFromQueue(item.index)}>
                  <Icon source={Icons.close} size={20} contentDescription="Remover da fila" />
                </IconButton>
              </Row>
            </ListItem.TrailingContent>
          )}
        </ListItem>
      );
    },
    [current, colors, queue.length],
  );

  return (
    <LazyColumn modifiers={[fillMaxSize()]}>
      <LazyColumn.Items data={items} keyExtractor={(i) => i.key} estimatedItemSize={72}>
        {render}
      </LazyColumn.Items>
    </LazyColumn>
  );
}
