# Google sign-in setup

Google login uses Spring Security's OpenID Connect authorization-code flow. The app stores Google's `sub` as the provider identity and does not retain Google API access tokens.

1. In Google Cloud Console, configure the OAuth consent screen and create an OAuth client ID with application type **Web application**.
2. Add the origin used to open the site to **Authorized JavaScript origins**.
3. Add the callback URI to **Authorized redirect URIs**. With `scripts/dev.ps1`, use `http://127.0.0.1:5173/login/oauth2/code/google` and open the site at `http://127.0.0.1:5173`. In the default Docker Compose app, use `http://127.0.0.1:8080/login/oauth2/code/google`.
4. Set these values in the local `.env` and restart the backend:

```dotenv
GOOGLE_OAUTH_ENABLED=true
GOOGLE_CLIENT_ID=your-client-id
GOOGLE_CLIENT_SECRET=your-client-secret
APP_FRONTEND_URL=http://127.0.0.1:5173
```

For the default Vite development setup, the callback is derived from the request host. Set `GOOGLE_REDIRECT_URI` only when the externally registered callback differs. For the Docker Compose app, the default callback is `http://127.0.0.1:8080/login/oauth2/code/google`.

For deployment, register the HTTPS site origin and callback, set `APP_FRONTEND_URL` to the public frontend origin, and configure `GOOGLE_REDIRECT_URI` to the exact public callback URI. Keep the client secret on the server; never put it in a `VITE_` variable.

Google identities whose verified email already belongs to a local account are refused with an account-conflict message. Users must first sign in locally; email equality alone never links accounts.
