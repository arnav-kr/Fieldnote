# Remote MCP gateway

Run one gateway per phone and assistant grant. The Android app opens an outbound HTTPS long poll. Requests and replies stay in process memory. The remote AI client receives tool results under the grant created on the phone.

Use Node.js 22 or later. Put the server behind a TLS reverse proxy that forwards to 127.0.0.1:8787. Disable body and authorization-header logging. Allow at least 30 seconds for upstream responses.

Configure an OAuth authorization server with an authorization-code and PKCE client registration for your MCP assistant. Register the assistant's exact redirect URI. Issue access tokens for the resource `PUBLIC_ORIGIN/mcp` with scope `fieldnote.read`. The issuer must provide RFC 7662 introspection with active, iss, sub, client_id, aud, exp and scope fields. Configure that client ID and secret in the assistant if it requires preregistration.

| Environment variable | Value |
| --- | --- |
| PUBLIC_ORIGIN | Public HTTPS origin, without a trailing slash |
| OAUTH_ISSUER | Authorization server issuer identifier |
| OAUTH_INTROSPECTION_URL | HTTPS introspection endpoint |
| INTROSPECTION_CLIENT_ID / INTROSPECTION_SECRET | Credentials authorized to introspect tokens |
| OAUTH_SUBJECT | Allowed account subject at the issuer |
| OAUTH_CLIENT_ID | Client identifier registered for the assistant |
| PHONE_KEY | Unique pairing secret, at least 32 characters |
| PORT | Optional loopback port, defaults to 8787 |

Run `node gateway/server.mjs`. Choose sources and history in **Connections → Share with another assistant → Remote access**. Enter the public origin and pairing secret and start sharing. In the assistant, add `PUBLIC_ORIGIN/mcp`. OAuth discovery uses `/.well-known/oauth-protected-resource/mcp`. The notification has a Disconnect action.

Run `node --test gateway/server.test.mjs` to exercise authorization claims, request routing and offline handling without a public host.
