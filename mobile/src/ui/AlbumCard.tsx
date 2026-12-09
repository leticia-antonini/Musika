import { Column, Text, useMaterialColors } from "@expo/ui/jetpack-compose";
import { clickable, padding, width } from "@expo/ui/jetpack-compose/modifiers";
import { memo } from "react";

import { Cover } from "@/ui/components";

type Props = {
  title: string;
  subtitle?: string;
  coverId?: string | null;
  size: number;
  onPress: () => void;
  /** Capa redonda (artistas). */
  round?: boolean;
};

/** Capa grande com título e subtítulo, para grades e carrosséis de álbuns e artistas. */
export const AlbumCard = memo(function AlbumCard({ title, subtitle, coverId, size, onPress, round }: Props) {
  const colors = useMaterialColors();
  return (
    <Column modifiers={[width(size), clickable(onPress)]}>
      <Cover coverId={coverId} size={size} radius={round ? size / 2 : 20} placeholderIcon={round ? "person" : "album"} />
      <Text style={{ typography: "titleSmall" }} maxLines={1} overflow="ellipsis" modifiers={[padding(4, 8, 4, 0)]}>
        {title}
      </Text>
      {subtitle ? (
        <Text
          style={{ typography: "bodySmall" }}
          color={colors.onSurfaceVariant}
          maxLines={1}
          overflow="ellipsis"
          modifiers={[padding(4, 0, 4, 0)]}
        >
          {subtitle}
        </Text>
      ) : null}
    </Column>
  );
});
