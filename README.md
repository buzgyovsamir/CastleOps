# CastleOps

CastleOps is a two-player online chess application and a portfolio project for Junior Developer and DevOps roles. Players sign in, share a game ID and play from separate browsers. The Java chess engine validates each move, and both boards receive the updated position over WebSocket.

## Run locally

Install Docker with Docker Compose, then clone the repository:

```sh
git clone https://github.com/buzgyovsamir/CastleOps.git
cd CastleOps
```

Create a local `.env` file next to `compose.yaml` and set a database password:

```dotenv
CASTLEOPS_DB_PASSWORD=replace_with_your_local_password
```

Keep `.env` out of Git. If you already have a CastleOps PostgreSQL volume, use the password associated with that volume.

**Build from source:**

```sh
docker compose up -d --build
docker compose ps
```

**Run the published images from GitHub Container Registry:**

```sh
docker compose -f compose.yaml -f compose.ghcr.yaml pull backend frontend
docker compose -f compose.yaml -f compose.ghcr.yaml up -d --no-build
```

Open **http://localhost:8081**. The Spring API is also available directly on `localhost:8080`, and PostgreSQL accepts local connections on port `5433`.

## Play a game

1. Open CastleOps in a regular browser window. Register or sign in, create a game as White and copy the game ID.
2. Open a private window or a second browser profile. Sign in with a different account and join the same game as Black.
3. Select the white pawn on `e2` to see its legal destinations. Play `e4`. Black should see the move without refreshing.
4. Reply with `e7` to `e5` as Black. White should see the reply immediately.

Each player sees the board from their own side. The interface shows whose turn it is, highlights the king in check, offers a piece choice on promotion and displays the result when the game ends.

## Architecture

| Component | Role |
| --- | --- |
| React, TypeScript and Vite | Account screens, lobby, interactive board and live game updates |
| NGINX | Serves the built frontend and proxies `/api` and `/ws` to Spring |
| Java 21 and Spring Boot | Game commands, versioned snapshots and STOMP broadcasts |
| Spring Security | Session-based login, CSRF protection and authenticated player identity |
| Java chess engine | Legal moves, king safety, position history and game results. The engine is independent of Spring and WebSocket |
| PostgreSQL, Spring Data JPA and Flyway | Persistent accounts, account queries and versioned schema migrations |
| Docker Compose and GitHub Actions | Local deployment, automated verification and container image publishing |
| Redis | Stores active games, accepted move history and game versions |

**Storage:** PostgreSQL stores player accounts. Redis stores each game's player IDs,
version and accepted move history. After a backend restart, Spring restores the
position by replaying the moves, and players can continue using the same game ID.
Players may need to sign in again after the restart.

## REST API and real-time updates

The server identifies the player from the authenticated session. Create and join requests have an empty body. A move contains the source square, destination square and, when needed, the promotion piece.

| Method | Path | Purpose |
| --- | --- | --- |
| `GET` | `/api/auth/csrf` | Get the CSRF token and header name |
| `POST` | `/api/auth/register` | Register an account |
| `POST` | `/api/auth/login` | Sign in with a form-encoded username and password |
| `GET` | `/api/auth/me` | Read the current account. A guest receives `401` |
| `POST` | `/api/auth/logout` | End the session |
| `POST` | `/api/games` | Create a game as White |
| `POST` | `/api/games/{gameId}/join` | Join an open game as Black |
| `GET` | `/api/games/{gameId}` | Read the current game snapshot |
| `POST` | `/api/games/{gameId}/moves` | Submit a move |

When testing with Postman or another HTTP client, retain the session cookie and send the CSRF header returned by `/api/auth/csrf` with POST requests. Fetch a fresh token after login. Use a separate cookie jar for each player.

Example JSON body for White's opening move:

```json
{
  "from": "e2",
  "to": "e4"
}
```

For promotion, add `promotionType` with `QUEEN`, `ROOK`, `BISHOP` or `KNIGHT`.

Clients connect to `/ws` using STOMP and subscribe to `/topic/games/{gameId}`. Each accepted join or move publishes the same snapshot returned by the REST request. After reconnecting, the frontend subscribes again and fetches the latest snapshot. It compares version numbers so a delayed response cannot roll the board back.

| Action in a new game | HTTP result | Game state |
| --- | --- | --- |
| White creates the game | `201 Created` | Version 0, waiting for Black |
| Black joins | `200 OK` | Version 1, White to move |
| White plays `e2` to `e4` | `200 OK` | Version 2, Black to move |
| White immediately attempts `d2` to `d4` | `409 Conflict` | Version 2, pawn still on `d2`, no broadcast |
| Black plays `e7` to `e5` | `200 OK` | Version 3, White to move |

## Chess engine

The engine supports castling and castling rights, en passant, all four promotions, checkmate, stalemate and basic insufficient-material detection. It tracks position history for threefold-repetition claims and automatic fivefold repetition, and the halfmove clock for fifty-move claims and the automatic seventy-five-move draw.

- **Draw offers.** A player can offer a draw on their turn. The opponent can respond immediately. The offer survives the offering player's move and expires on the opponent's next legal move or when the game ends.
- **Draw claims.** An accepted claim based on an intended move ends the game before that move is played. A rejected claim preserves the position and any pending offer. Checkmate takes precedence at the seventy-five-move threshold.
- **Resignation.** The result takes the opponent's mating material into account. Complex dead positions involving blocked pawns remain a known limitation. Player clocks are outside the current feature set.

`ChessGame` is the entry point to the engine. Legal-move queries temporarily apply and undo moves on mutable game state. Callers must coordinate access to each game, including reads and snapshot creation.

## Automated verification

The backend suite covers engine rules, registration and login, game commands, concurrent operations and WebSocket delivery. Initial-position perft tests verify move counts through depth four. Dedicated cases exercise castling, en passant and promotion.

The concurrent registration test submits two requests for the same username with different capitalization. It checks all three outcomes: one `201 Created`, one `409 Conflict` and exactly one account in PostgreSQL.

To run backend verification, use JDK 21 and a dedicated PostgreSQL test database. Set `CASTLEOPS_DB_URL`, `CASTLEOPS_DB_USERNAME` and `CASTLEOPS_DB_PASSWORD` in the shell that runs Maven. From `castleops-backend`:

```powershell
.\mvnw.cmd verify
```

On Linux or macOS, use `./mvnw verify`. To check the frontend build, run the following from `castleops-frontend`:

```sh
npm ci
npm run build
```

## Login performance baseline

The k6 scenario in `load-tests/login.js` exercises the running Compose stack through NGINX. Each virtual user obtains a CSRF token, submits a login with the same test account and waits one second before the next iteration. The `login_duration` metric measures the login POST itself.

| Local run | Successful logins | Logins/s | Mean login time | p95 login time | Passed checks |
| --- | ---: | ---: | ---: | ---: | ---: |
| 1 virtual user, 30 seconds | 27 | 0.89 | 112.73 ms | 147.67 ms | 54/54 |
| 5 virtual users, 30 seconds | 135 | 4.42 | 118.47 ms | 149.09 ms | 270/270 |

Each iteration checks both the CSRF response (`200`) and the login response (`204`). These two short runs provide a local baseline for future comparisons. Maximum capacity and gameplay performance remain unmeasured.
## Gameplay performance baseline

One k6 virtual user ran 20 games sequentially against the local Docker Compose stack.
In each game, two accounts signed in using separate sessions. White created the game,
Black joined, and the players made the opening moves `e2-e4` and `e7-e5`.
The script checked the game version, side to move and final pawn positions.

| Games | Accepted moves | Mean move time | Median | p95 | Passed checks | HTTP failures |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 20 | 40 | 8.10 ms | 7.76 ms | 11.13 ms | 300/300 | 0/200 |


| Active game storage | Accepted moves | Mean | Median | p95 | Passed checks | HTTP failures |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| In-memory | 40 | 8.10 ms | 7.76 ms | 11.13 ms | 300/300 | 0/200 |
| Redis | 40 | 13.06 ms | 11.67 ms | 19.58 ms | 300/300 | 0/200 |

The `move_duration` metric measures the HTTP response time for an accepted move.
Concurrent games and WebSocket delivery latency require separate measurements.

## CI and container images

GitHub Actions runs Maven verification against PostgreSQL and builds the React frontend. After successful checks on a push to `main`, the workflow publishes two images to GitHub Container Registry:

- `ghcr.io/buzgyovsamir/castleops-backend`
- `ghcr.io/buzgyovsamir/castleops-frontend`

Both images carry a `sha-<full-commit-sha>` tag that links the build to its source revision. `compose.ghcr.yaml` selects a published version for local deployment.