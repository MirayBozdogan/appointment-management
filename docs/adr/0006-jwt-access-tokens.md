# 6. Authenticate with JWT access tokens issued by the application

- Status: Accepted
- Date: 2026-12-13

## Context

The API will be used by a Next.js frontend (customer booking flow and business dashboard) and
needs to know who is calling: customers may only see their own appointments, waitlist entries
and offers, and only a business's owner may manage it. There is one backend and no external
identity provider.

## Decision

- Users register with an email and a password at `POST /api/auth/register`. Passwords are
  hashed with BCrypt through Spring Security's `DelegatingPasswordEncoder`, so a stored hash
  carries an `{bcrypt}` prefix and the algorithm can be changed later.
- `POST /api/auth/login` returns a signed JWT access token that is valid for one hour. Clients
  send it as `Authorization: Bearer <token>`.
- Tokens are signed with **HS256** and a secret from configuration (`APP_JWT_SECRET`). The same
  application issues and checks them, so a shared secret is enough.
- Spring Security's OAuth2 resource server support checks the signature, the expiry and the
  issuer of the token on every request. The server keeps no session.
- The token only says who the user is (`sub` is the user id). Roles and business memberships
  are read from the database on each request.
- Login gives the same 401 answer for an unknown email and a wrong password. For an unknown
  email it still checks a dummy hash, so the response time does not reveal which emails exist.

## Alternatives considered

- **Server-side sessions with a cookie.** Easy to revoke, but needs CSRF protection and shared
  session storage once there is more than one instance, and the frontend runs on another
  origin. Rejected for now.
- **An external identity provider** (Keycloak, Auth0, Spring Authorization Server). The right
  choice for many clients or single sign-on, but it is another service to run before it is
  needed. If tokens come from one later, only the decoder changes (RS256 and a JWKS URL).
- **RS256 with a key pair.** Needed when other services must check tokens without being able to
  issue them. That is not the case here.
- **Roles in the token.** Saves a query per request, but a removed membership would stay valid
  until the token expires.

## Consequences

- A token cannot be revoked before it expires; the one-hour lifetime limits the damage. There
  is no refresh token yet, so users log in again after an hour.
- Every environment except local development must set `APP_JWT_SECRET` to its own random value
  of at least 32 bytes. The default in `application.yml` is public.
- Tests either log in through the API or sign tokens with the application's `JwtEncoder`.
