#!/usr/bin/env bash
# Creates the Dinduy Frame signing keystore and prints the GitHub secrets to add.
# Usage: scripts/generate-keystore.sh [output.jks]
# Never commit the .jks file (it is git-ignored); store it somewhere safe. Losing it means users cannot update the app.
set -euo pipefail
OUT="${1:-dinduyframe.jks}"
ALIAS="${KS_ALIAS:-dinduyframe}"
if [ -e "$OUT" ]; then echo "Refusing to overwrite existing $OUT" >&2; exit 1; fi
read -r -s -p "Choose a keystore password (min 6 chars): " PASS; echo
keytool -genkeypair -keystore "$OUT" -storetype PKCS12 -alias "$ALIAS" \
  -keyalg RSA -keysize 4096 -validity 10000 \
  -storepass "$PASS" -keypass "$PASS" \
  -dname "CN=Dinduy Frame, OU=Dinduy, O=Dinduy, C=ID"
echo
echo "Add these four secrets in GitHub: Settings > Secrets and variables > Actions"
echo "  KS_ALIAS  = $ALIAS"
echo "  KS_PASS   = (the password you typed)"
echo "  KEY_PASS  = (the same password; PKCS12 uses one password for store and key)"
echo "  KEYSTORE_B64 = the text between the lines below"
echo "----- KEYSTORE_B64 -----"
base64 -w0 "$OUT" 2>/dev/null || base64 "$OUT" | tr -d '\n'
echo
echo "----- end -----"
