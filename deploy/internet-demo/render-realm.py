#!/usr/bin/env python3
"""Write the Keycloak realm import from environment variables. No secrets in git."""

import json
import os
import sys
from pathlib import Path


def need(name: str) -> str:
    value = os.environ.get(name, "").strip()
    if not value:
        print(f"missing {name}", file=sys.stderr)
        sys.exit(1)
    return value


def user(username: str, first: str, last: str, password: str, group: str) -> dict:
    return {
        "username": username,
        "enabled": True,
        "emailVerified": True,
        "firstName": first,
        "lastName": last,
        "email": f"{username.lower()}@demo.justrunit.io",
        "credentials": [{"type": "password", "value": password, "temporary": False}],
        "groups": [group],
    }


def main() -> None:
    out = Path(sys.argv[1] if len(sys.argv) > 1 else "runtime/realm/justrunit-realm.json")
    out.parent.mkdir(parents=True, exist_ok=True)
    realm = {
        "realm": "justrunit",
        "enabled": True,
        "displayName": "Just Run It",
        "sslRequired": "external",
        "registrationAllowed": False,
        "loginWithEmailAllowed": False,
        "duplicateEmailsAllowed": False,
        "resetPasswordAllowed": False,
        "editUsernameAllowed": False,
        "bruteForceProtected": True,
        "verifyEmail": False,
        "loginTheme": "keycloak",
        "internationalizationEnabled": False,
        "passwordPolicy": "length(12) and upperCase(1) and lowerCase(1) and digits(1) and specialChars(1)",
        "roles": {
            "realm": [
                {"name": "default-roles-justrunit", "composite": False, "clientRole": False}
            ]
        },
        "groups": [
            {"name": "automation-admins", "path": "/automation-admins"},
            {"name": "automation-operators", "path": "/automation-operators"},
            {"name": "automation-viewers", "path": "/automation-viewers"},
        ],
        "clients": [
            {
                "clientId": "justrunit-demo",
                "name": "Just Run It",
                "enabled": True,
                "publicClient": False,
                "secret": need("OIDC_CLIENT_SECRET"),
                "clientAuthenticatorType": "client-secret",
                "redirectUris": ["https://demo.justrunit.io/login/oauth2/code/oidc"],
                "webOrigins": ["https://demo.justrunit.io"],
                "standardFlowEnabled": True,
                "directAccessGrantsEnabled": False,
                "serviceAccountsEnabled": False,
                "frontchannelLogout": True,
                "protocol": "openid-connect",
                "fullScopeAllowed": True,
                "attributes": {
                    "post.logout.redirect.uris": "https://demo.justrunit.io/login?logout",
                    "oauth2.device.authorization.grant.enabled": "false",
                    "backchannel.logout.session.required": "true",
                },
                "defaultClientScopes": ["web-origins", "acr", "profile", "roles", "email", "basic"],
                "protocolMappers": [
                    {
                        "name": "groups",
                        "protocol": "openid-connect",
                        "protocolMapper": "oidc-group-membership-mapper",
                        "consentRequired": False,
                        "config": {
                            "full.path": "false",
                            "id.token.claim": "true",
                            "access.token.claim": "true",
                            "claim.name": "groups",
                            "userinfo.token.claim": "true",
                        },
                    }
                ],
            },
            {
                "clientId": "justrunit-agent",
                "name": "Just Run It Agent",
                "enabled": True,
                "publicClient": False,
                "secret": need("AGENT_CLIENT_SECRET"),
                "clientAuthenticatorType": "client-secret",
                "standardFlowEnabled": False,
                "implicitFlowEnabled": False,
                "directAccessGrantsEnabled": False,
                "serviceAccountsEnabled": True,
                "protocol": "openid-connect",
                "fullScopeAllowed": True,
                "protocolMappers": [
                    {
                        "name": "groups",
                        "protocol": "openid-connect",
                        "protocolMapper": "oidc-hardcoded-claim-mapper",
                        "consentRequired": False,
                        "config": {
                            "claim.name": "groups",
                            "claim.value": "automation-operators",
                            "jsonType.label": "String",
                            "id.token.claim": "false",
                            "access.token.claim": "true",
                            "userinfo.token.claim": "false",
                        },
                    }
                ],
            },
        ],
        "users": [
            user("Jim-Stout", "Jim", "Stout", need("JIM_STOUT_PASSWORD"), "/automation-admins"),
            user("Rob-Sims", "Rob", "Sims", need("ROB_SIMS_PASSWORD"), "/automation-admins"),
            user("Jim-Owner", "Jim", "Owner", need("JIM_OWNER_PASSWORD"), "/automation-operators"),
            user("Jim-Viewer", "Jim", "Viewer", need("JIM_VIEWER_PASSWORD"), "/automation-viewers"),
        ],
    }
    out.write_text(json.dumps(realm, indent=2) + "\n")
    # Keycloak in the container runs as uid 1000 and must be able to read the import.
    # The directory is not web-accessible. Do not copy this file off the host.
    out.chmod(0o644)
    print(out)


if __name__ == "__main__":
    main()
