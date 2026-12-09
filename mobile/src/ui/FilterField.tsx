import { Icon, IconButton, OutlinedTextField, Shape, Text, useNativeState } from "@expo/ui/jetpack-compose";
import { fillMaxWidth, padding } from "@expo/ui/jetpack-compose/modifiers";

import { Icons } from "@/ui/icons";

/** Campo de filtro das listas longas (sem diferenciar acentos nem maiúsculas). */
export function FilterField({ placeholder, onChange }: { placeholder: string; onChange: (q: string) => void }) {
  const value = useNativeState("");
  return (
    <OutlinedTextField
      value={value}
      onValueChange={onChange}
      singleLine
      shape={Shape.Pill({})}
      keyboardOptions={{ imeAction: "search", autoCorrectEnabled: false }}
      modifiers={[fillMaxWidth(), padding(16, 4, 16, 8)]}
    >
      <OutlinedTextField.LeadingIcon>
        <Icon source={Icons.search} size={24} />
      </OutlinedTextField.LeadingIcon>
      <OutlinedTextField.Placeholder>
        <Text>{placeholder}</Text>
      </OutlinedTextField.Placeholder>
      <OutlinedTextField.TrailingIcon>
        <IconButton
          onClick={() => {
            value.set("");
            onChange("");
          }}
        >
          <Icon source={Icons.close} size={20} contentDescription="Limpar" />
        </IconButton>
      </OutlinedTextField.TrailingIcon>
    </OutlinedTextField>
  );
}
