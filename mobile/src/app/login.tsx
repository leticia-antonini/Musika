import {
  Button,
  Column,
  OutlinedTextField,
  Spacer,
  Surface,
  Text,
  useMaterialColors,
  useNativeState,
} from "@expo/ui/jetpack-compose";
import { fillMaxSize, fillMaxWidth, height, padding, verticalScroll } from "@expo/ui/jetpack-compose/modifiers";
import { useState } from "react";
import { useSafeAreaInsets } from "react-native-safe-area-context";

import { errorText } from "@/api/client";
import { login, useSession } from "@/state/session";
import { LoadingBlock } from "@/ui/components";
import { ThemedHost } from "@/ui/theme";

function LoginForm() {
  const session = useSession();
  const colors = useMaterialColors();
  const insets = useSafeAreaInsets();
  const initialServer = session.status === "signedOut" ? (session.lastServerUrl ?? "") : "";
  const server = useNativeState(initialServer);
  const user = useNativeState("");
  const pass = useNativeState("");
  const [values, setValues] = useState({ server: initialServer, user: "", pass: "" });
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(
    session.status === "signedOut" ? (session.message ?? null) : null,
  );

  const canSubmit = !busy && values.server.trim() && values.user.trim() && values.pass;

  const submit = async () => {
    if (!canSubmit) return;
    setBusy(true);
    setError(null);
    try {
      await login(values.server, values.user, values.pass);
    } catch (e) {
      setError(e instanceof Error && e.name === "Error" ? e.message : errorText(e));
      setBusy(false);
    }
  };

  return (
    <Column modifiers={[fillMaxSize(), verticalScroll(), padding(24, insets.top + 48, 24, insets.bottom + 24)]}>
      <Text style={{ typography: "displayMedium", fontWeight: "700" }} color={colors.primary}>
        Musika
      </Text>
      <Text style={{ typography: "bodyLarge" }} color={colors.onSurfaceVariant}>
        Entre no seu servidor de músicas.
      </Text>
      <Spacer modifiers={[height(32)]} />
      <OutlinedTextField
        value={server}
        onValueChange={(v) => setValues((s) => ({ ...s, server: v }))}
        singleLine
        enabled={!busy}
        keyboardOptions={{ keyboardType: "uri", autoCorrectEnabled: false, capitalization: "none", imeAction: "next" }}
        modifiers={[fillMaxWidth()]}
      >
        <OutlinedTextField.Label>
          <Text>Servidor</Text>
        </OutlinedTextField.Label>
        <OutlinedTextField.Placeholder>
          <Text>192.168.0.10:4533</Text>
        </OutlinedTextField.Placeholder>
      </OutlinedTextField>
      <Spacer modifiers={[height(12)]} />
      <OutlinedTextField
        value={user}
        onValueChange={(v) => setValues((s) => ({ ...s, user: v }))}
        singleLine
        enabled={!busy}
        keyboardOptions={{ autoCorrectEnabled: false, capitalization: "none", imeAction: "next" }}
        modifiers={[fillMaxWidth()]}
      >
        <OutlinedTextField.Label>
          <Text>Usuário</Text>
        </OutlinedTextField.Label>
      </OutlinedTextField>
      <Spacer modifiers={[height(12)]} />
      <OutlinedTextField
        value={pass}
        onValueChange={(v) => setValues((s) => ({ ...s, pass: v }))}
        singleLine
        enabled={!busy}
        visualTransformation="password"
        keyboardOptions={{ keyboardType: "password", imeAction: "go" }}
        keyboardActions={{ onGo: () => void submit() }}
        isError={!!error}
        modifiers={[fillMaxWidth()]}
      >
        <OutlinedTextField.Label>
          <Text>Senha</Text>
        </OutlinedTextField.Label>
      </OutlinedTextField>
      {error ? (
        <Text style={{ typography: "bodyMedium" }} color={colors.error} modifiers={[padding(4, 8, 4, 0)]}>
          {error}
        </Text>
      ) : null}
      <Spacer modifiers={[height(24)]} />
      {busy ? (
        <LoadingBlock />
      ) : (
        <Button onClick={() => void submit()} enabled={!!canSubmit} modifiers={[fillMaxWidth(), height(56)]}>
          <Text style={{ typography: "titleMedium" }}>Entrar</Text>
        </Button>
      )}
    </Column>
  );
}

export default function LoginScreen() {
  return (
    <ThemedHost style={{ flex: 1 }}>
      <Surface modifiers={[fillMaxSize()]}>
        <LoginForm />
      </Surface>
    </ThemedHost>
  );
}
