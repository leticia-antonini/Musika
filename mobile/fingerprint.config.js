/**
 * O runtimeVersion do app é o fingerprint do código nativo. Subir só a versão (version/versionCode)
 * não muda o nativo, então não deve impedir que updates OTA cheguem ao APK instalado.
 * @type {import('expo/fingerprint').Config}
 */
const { SourceSkips } = require("expo/fingerprint");

module.exports = {
  sourceSkips: SourceSkips.ExpoConfigVersions,
};
