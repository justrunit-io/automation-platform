# Security policy

Report a suspected vulnerability in Just Run It in private. Do not open a public issue, pull request, or discussion that includes exploit details, proof-of-concept code, or a live target.

Email [Rob@Justrunit.io](mailto:Rob@Justrunit.io) with:

- the version, image tag, or commit you tested
- the component: control plane, agent, Helm chart, or a demo stack
- what an attacker could do, described at a high level
- whether you have a fix you can share privately

Do not include production credentials or customer data. We will reply with what we can say about impact and a fix. Give us time to ship a fix before any public write-up.

Compose does not ship passwords. Set them in `.env` before you start the stack. A report that only says the example file has empty password fields is not a vulnerability.

How sign-in, RBAC, OIDC, and agent authentication behave is documented in [docs/SECURITY.md](docs/SECURITY.md). This file is only the private reporting path.
