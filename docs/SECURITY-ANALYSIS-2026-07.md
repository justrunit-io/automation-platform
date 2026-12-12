# Security analysis — Enterprise Automation Platform

**Date:** 2026-07-26  
**Scope:** Application design review + dependency scan of **runtime** JARs  
**Scanner:** Trivy 0.72.0 (`rootfs` on `mvn dependency:copy-dependencies` output)  
**Severities reported:** CRITICAL and HIGH only  

### Status after remediation (same day)

| Item | Before | After |
|------|--------|-------|
| Spring Boot parent | **3.3.5** | **3.5.16** |
| PostgreSQL JDBC pin | (BOM) | **42.7.12** (`postgresql.version`) |
| Trivy CRITICAL | 11 | **0** |
| Trivy HIGH | 25 | **0** |
| Full test suite | — | **PASS** on 3.5.16 |

---

## 1. Executive summary (original scan + fix)

| Area | Result (at scan on 3.3.5) |
|------|--------|
| **Dependency CRITICAL** | **Yes — present** (Tomcat embed, Spring Security, Thymeleaf) |
| **Dependency HIGH** | **Yes — multiple** (Tomcat, Jackson, PostgreSQL JDBC, Spring Boot/Framework, etc.) |
| **Primary root cause** | Parent BOM **Spring Boot 3.3.5** pulled older Tomcat **10.1.31**, Security **6.3.4**, Thymeleaf **3.1.2**, Jackson **2.17.2** |
| **Remediation applied** | Upgrade parent to **3.5.16** + pin JDBC **42.7.12**; re-scan clean for CRITICAL/HIGH |
| **App design risks** | Separate from CVEs: COMMAND shell execution, default lab passwords, API CSRF off, agent Basic auth |

**Post-upgrade:** Runtime dependency scan shows **no known CRITICAL or HIGH** findings (Trivy). Continue MEDIUM tracking and periodic re-scans.

---

## 2. Method

1. Resolved runtime dependencies via Maven for `server` (and agent as applicable).  
2. Copied runtime JARs and scanned with Trivy (CRITICAL + HIGH).  
3. Cross-checked key Spring Boot advisories (CVE-2026-40976, CVE-2026-40972) for applicability.  
4. Reviewed application security controls (`SecurityConfig`, execution model, defaults).

**Not covered in this pass:** container base-image OS CVEs (Temurin Alpine), full DAST, secrets in deploy env, supply-chain signing.

---

## 3. Stack versions (selected)

### After upgrade (3.5.16 BOM)

| Component | Resolved version |
|-----------|------------------|
| Spring Boot | **3.5.16** |
| Spring Security | **6.5.11** |
| Tomcat embed | **10.1.55** |
| Thymeleaf | **3.1.5.RELEASE** |
| Jackson databind | **2.21.4** |
| Logback | **1.5.34** |
| PostgreSQL JDBC | **42.7.12** (pinned) |

### Before upgrade (3.3.5 BOM) — historical

| Component | Resolved version (3.3.5 BOM) |
|-----------|------------------------------|
| Spring Boot | 3.3.5 |
| Spring Framework | 6.1.14 |
| Spring Security | 6.3.4 |
| Tomcat embed | 10.1.31 |
| Thymeleaf | 3.1.2.RELEASE |
| Jackson | 2.17.2 |
| Logback | 1.5.11 |
| PostgreSQL JDBC | 42.7.4 |
| H2 | 2.2.224 |
| nimbus-jose-jwt | 9.37.3 |
| SnakeYAML | 2.2 |

---

## 4. CRITICAL dependency findings

| CVE | Package | Installed | Fixed (per Trivy) | Notes |
|-----|---------|-----------|-------------------|--------|
| **CVE-2025-24813** | tomcat-embed-core | 10.1.31 | ≥ **10.1.35** | Partial PUT → potential RCE / corruption (critical Tomcat issue) |
| **CVE-2026-41293** | tomcat-embed-core | 10.1.31 | ≥ **10.1.55** | HTTP/2 request headers not validated |
| **CVE-2026-43512** | tomcat-embed-core | 10.1.31 | ≥ **10.1.55** | Digest auth bypass (if digest used) |
| **CVE-2026-43515** | tomcat-embed-core | 10.1.31 | ≥ **10.1.55** | Improper authorization / security bypass |
| **CVE-2026-22732** | spring-security-web | 6.3.4 | 6.5.9 / 7.0.4 | Security policy bypass / info disclosure via unwritten HTTP headers |
| **CVE-2026-40477** | thymeleaf / thymeleaf-spring6 | 3.1.2 | ≥ **3.1.4** | SSTI / expression security bypass |
| **CVE-2026-40478** | thymeleaf / thymeleaf-spring6 | 3.1.2 | ≥ **3.1.4** | SSTI / expression execution bypass |
| **CVE-2026-41901** | thymeleaf / thymeleaf-spring6 | 3.1.2 | ≥ **3.1.5** | SSTI via expression execution bypass |

### Applicability notes (CRITICAL)

- **Tomcat:** Embedded in every web request path — treat as **in-scope and urgent**. Prefer BOM upgrade that pulls Tomcat ≥ 10.1.55 (or whatever the latest 10.1.x is at upgrade time).  
- **Spring Security CVE-2026-22732:** Needs version bump with Boot parent; verify exploit conditions against our filter chain after upgrade.  
- **Thymeleaf SSTI CVEs:** Risk is highest if untrusted input reaches template expressions. This app is mostly server-side Thymeleaf with authenticated operators; still **must patch** — SSTI is CRITICAL when reachable.  
- **CVE-2026-40976** (Spring Boot default security + Actuator): **Not applicable** as described — app has a **custom** `SecurityConfig` and is not “no Spring Security configuration of its own.” Affects Boot 4.0.0–4.0.5 primarily.  
- **CVE-2026-40972** (DevTools remote secret timing): **Low relevance** if `spring-boot-devtools` is not on the production classpath (it is not a declared production dependency here). Still resolved by Boot upgrade if present transitively (it is not).

---

## 5. HIGH dependency findings (selected)

| Area | Examples | Direction |
|------|----------|-----------|
| **Tomcat 10.1.31** | CVE-2024-50379, CVE-2024-56337, CVE-2025-48988/89, CVE-2025-52520, CVE-2025-53506, CVE-2025-55752, multiple 2026 DoS/smuggling/OCSP issues | Upgrade Tomcat via Boot BOM |
| **Jackson 2.17.2** | GHSA-r7wm-3cxj-wff9, CVE-2026-54512, CVE-2026-54513 | Upgrade Jackson (via Boot 3.4+/3.5+) |
| **PostgreSQL JDBC 42.7.4** | CVE-2025-49146, CVE-2026-42198, CVE-2026-54291 | Bump to ≥ 42.7.12 (or latest 42.7.x) |
| **Spring Boot 3.3.5** | CVE-2025-22235, CVE-2026-40973, actuator CF auth issues | Upgrade Boot line |
| **Spring Security crypto 6.3.4** | CVE-2025-22228 (BCrypt max length) | Upgrade Security |
| **Spring Framework 6.1.14** | CVE-2025-41249 | Upgrade Framework via Boot |
| **json-smart 2.5.1** | CVE-2024-57699 DoS | Transitive via OIDC stack — upgrade path |

**MEDIUM (notable, not full list):** e.g. **CVE-2025-53864** nimbus-jose-jwt 9.37.3 (nested JWT DoS; fixed in 9.37.4+); **logback 1.5.11** vs **CVE-2025-11226** (ACE in conditional config, fixed ≥ 1.5.19 — requires attacker influence on config/env).

---

## 6. Application-level security (design, not CVEs)

These are **product risks** even with perfect dependency hygiene:

| Risk | Severity | Detail |
|------|----------|--------|
| **COMMAND = OS shell** | Critical capability | Any ADMIN who can define/run jobs can execute shell as the process user. By design for “Just Run It”; mitigate with OS user isolation, path allowlists, preferred agents, no shared multi-tenant hosts. |
| **Default credentials** | High (lab) | Compose and Helm ship no passwords. Set them in `.env` before the first start. A jar with no env still has a local development fallback. Do not expose that process. |
| **API CSRF disabled** | Medium | `/api/**` ignores CSRF (machine clients). Fine for Basic/token APIs if TLS + strong credentials; cookie session must not call API without CSRF. |
| **Agent Basic auth** | Medium | Long-lived passwords; prefer mTLS or short-lived tokens later. |
| **Actuator** | Low–Med | Health/info public; metrics/prometheus exposed in config — lock down in prod (`management.endpoints.web.exposure`). |
| **H2 console** | High if enabled in prod | Enabled on default profile; **disabled** on `postgres` profile. Never enable H2 in production. |
| **Hibernate ddl-auto=update** | Med (ops) | Schema drift / accidental change risk — use Flyway for prod. |

**Positives already present:**
- Custom Spring Security filter chain with role separation  
- BCrypt password encoding  
- CSRF for browser forms  
- Optional OIDC  
- Execution cancel, audit events, failure logs  

---

## 7. Remediation plan (ordered)

### P0 — this sprint (dependency hygiene)

1. **Bump Spring Boot parent** from `3.3.5` → latest **3.5.x** (or current **3.4.x** OSS) in root `pom.xml`.  
2. Run full test suite; fix any deprecations.  
3. Re-run Trivy; aim for **zero CRITICAL** on runtime deps.  
4. Explicitly pin if needed after BOM:  
   - `tomcat.version` ≥ latest 10.1.x  
   - `thymeleaf.version` ≥ 3.1.5  
   - `postgresql.version` ≥ 42.7.12  

### P1 — production hardening (Just Run It)

1. Force strong bootstrap passwords / fail start if defaults detected.  
2. Production profile: no H2, no open metrics, TLS at reverse proxy.  
3. COMMAND allowlist or restricted OS user for agents.  
4. Document that agents are **trusted compute**, not multi-tenant sandboxes.  

### P2 — process

1. Add CI job: `trivy fs` / OWASP dependency-check on each PR.  
2. Dependabot or Renovate on Maven BOM.  

---

## 8. Verdict

### After Spring Boot 3.5.16 upgrade

| Claim | Accurate? |
|-------|-----------|
| “No known **CRITICAL** in runtime deps (Trivy)” | **Yes** (as of re-scan 2026-07-26) |
| “No known **HIGH** in runtime deps (Trivy)” | **Yes** (as of re-scan 2026-07-26) |
| “App has a reasonable security *model*” | **Yes**, with COMMAND treated as privileged |
| “No further security work needed” | **No** — design risks + MEDIUM CVEs + periodic re-scan remain |

### Before upgrade (historical)

| Claim | Accurate? |
|-------|-----------|
| “No known critical/high on 3.3.5” | **No** |

**Bottom line:** BOM upgrade to **3.5.16** cleared Trivy CRITICAL/HIGH on runtime dependencies. Keep scanning in CI; plan Boot 4.x when ready for a larger migration.

---

## 9. Re-scan command

```bash
cd /mnt/c/Users/rober/develop/automation-platform
mvn -pl server -q dependency:copy-dependencies -DincludeScope=runtime -DoutputDirectory=/tmp/ap-deps/jars
trivy rootfs --scanners vuln --severity CRITICAL,HIGH /tmp/ap-deps/jars
```

---

*Analysis generated for product/security planning. Confirm fixed versions against current NVD/vendor advisories at upgrade time.*
