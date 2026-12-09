/**
 * Assina o APK de release com a keystore fixa do Musika, a mesma do app Kotlin, para o Android
 * aceitar instalar por cima. A chave vem de variáveis de ambiente (no release.yml, dos secrets
 * ANDROID_*); sem elas a release usa a chave de debug, só para teste local.
 * Veja "Assinatura do APK" no README.
 */
const { withAppBuildGradle } = require("expo/config-plugins");

const MARKER = "// musika-release-signing";

const SIGNING_CONFIG = `
        ${MARKER}
        if (System.getenv("MUSIKA_KEYSTORE_FILE")) {
            release {
                storeFile file(System.getenv("MUSIKA_KEYSTORE_FILE"))
                storePassword System.getenv("MUSIKA_KEYSTORE_PASSWORD")
                keyAlias System.getenv("MUSIKA_KEY_ALIAS")
                keyPassword System.getenv("MUSIKA_KEY_PASSWORD")
            }
        }`;

function applySigning(gradle) {
  if (gradle.includes(MARKER)) return gradle;
  const withConfig = gradle.replace(/signingConfigs\s*\{/, (m) => `${m}${SIGNING_CONFIG}`);
  if (withConfig === gradle) throw new Error("withReleaseSigning: bloco signingConfigs não encontrado");
  // Dentro de buildTypes.release, troca a chave de debug pela de release quando existir.
  const releaseBlock = /(buildTypes\s*\{[\s\S]*?release\s*\{[\s\S]*?)signingConfig\s+signingConfigs\.debug/;
  const result = withConfig.replace(
    releaseBlock,
    "$1signingConfig signingConfigs.findByName('release') ?: signingConfigs.debug",
  );
  if (result === withConfig) throw new Error("withReleaseSigning: signingConfig do buildType release não encontrado");
  return result;
}

module.exports = (config) =>
  withAppBuildGradle(config, (cfg) => {
    cfg.modResults.contents = applySigning(cfg.modResults.contents);
    return cfg;
  });
module.exports.applySigning = applySigning;
