import { useLocalSearchParams } from "expo-router";

import { DetailScreen } from "@/ui/Detail";
import { FolderContent } from "@/ui/FolderContent";

export default function FolderScreen() {
  const path = useLocalSearchParams<{ path?: string }>().path ?? "";
  const name = path.split("/").filter(Boolean).pop() ?? "Pastas";
  return (
    <DetailScreen title={name}>
      <FolderContent path={path} />
    </DetailScreen>
  );
}
