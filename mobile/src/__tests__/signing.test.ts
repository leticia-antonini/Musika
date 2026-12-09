// eslint-disable-next-line @typescript-eslint/no-require-imports
const { applySigning } = require("../../plugins/withReleaseSigning");

const GRADLE = `
android {
    signingConfigs {
        debug {
            storeFile file('debug.keystore')
        }
    }
    buildTypes {
        debug {
            signingConfig signingConfigs.debug
        }
        release {
            signingConfig signingConfigs.debug
            minifyEnabled false
        }
    }
}`;

describe("withReleaseSigning", () => {
  it("assina a release com a chave dos secrets, mantendo o debug", () => {
    const out: string = applySigning(GRADLE);
    expect(out).toContain('System.getenv("MUSIKA_KEYSTORE_FILE")');
    expect(out).toContain("signingConfig signingConfigs.findByName('release') ?: signingConfigs.debug");
    // O buildType debug continua com a chave de debug.
    expect(out.match(/signingConfig signingConfigs\.debug$/m)).not.toBeNull();
    // Rodar de novo não duplica.
    expect(applySigning(out)).toBe(out);
  });
});
