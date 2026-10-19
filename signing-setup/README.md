# AJPrint stable signing setup

This directory documents the stable release-signing flow. The private keystore and passwords must stay out of Git.

## Configure once in GitHub
1. In repository Settings → Secrets and variables → Actions, add these repository secrets:
   - `AJPRINT_KEYSTORE_BASE64`: base64-encoded bytes of the trusted release keystore
   - `AJPRINT_STORE_PASSWORD`: keystore password
   - `AJPRINT_KEY_PASSWORD`: key password
   - `AJPRINT_KEY_ALIAS`: key alias (for the provided key, `ajprint`)
2. Add repository variable `AJPRINT_RELEASE_SIGNING_ENABLED` with value `true` only after the secrets are present.
3. The workflow decodes the key into `app/ajprint.jks`, builds `assembleRelease`, checks APK archive integrity and prints the signing certificate SHA-256 fingerprint. It never prints passwords or the key.

## Important
The supplied key's fingerprint is `6D:40:31:47:A0:E8:7B:F9:94:66:C6:CC:C9:EA:E2:B7:8F:05:E6:56:CD:D1:0B:8A:E1:F2:37:0E:23:C1:E3:68`. This does NOT prove it matches the certificate on the already-installed app. Compare fingerprints before expecting an in-place update. Do not use a newly generated key as a replacement for a known existing app-signing key.

If the enable variable is not `true`, CI continues to build and validate a debug APK only. The stable release signing step is deliberately opt-in until repository secrets are configured.