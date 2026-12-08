# Security

Report problems with account tokens, proxy credentials or the encrypted account store
privately through [Report a vulnerability](https://github.com/SpolzerMod/twinly/security/advisories/new),
not in a public issue. Only the latest release is supported.

## How logins are stored

- Microsoft sign-in uses the device code flow: the password is entered only on Microsoft's site.
- Tokens and proxy settings in `.minecraft/twinly/accounts.json` and `config.json` are encrypted:
  Windows DPAPI on Windows (bound to your Windows user), AES-GCM with a local `secret.key` elsewhere.
- Twinly sends tokens only to Microsoft and Mojang, as the launcher does. It has no server of its
  own and no telemetry.

Deleting an account in Twinly deletes its stored tokens.
