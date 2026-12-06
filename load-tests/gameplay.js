import http from 'k6/http'
import { check, fail } from 'k6'
import { Trend } from 'k6/metrics'

const baseUrl = __ENV.BASE_URL || 'http://host.docker.internal:8081'
const moveDuration = new Trend('move_duration', true)

export const options = {
  vus: Number(__ENV.VUS || 1),
  iterations: Number(__ENV.GAMES || 1),
  thresholds: {
    checks: ['rate==1'],
  },
}

function expect(label, condition) {
  if (!check(condition, { [label]: value => value === true })) {
    fail(label)
  }
}

function getCsrf(jar, side) {
  const response = http.get(`${baseUrl}/api/auth/csrf`, { jar })
  expect(`${side}: CSRF returned 200`, response.status === 200)

  const { headerName, token } = response.json()
  return { [headerName]: token }
}

function login(side, username, password) {
  const jar = new http.CookieJar()
  const headers = getCsrf(jar, side)

  const response = http.post(
    `${baseUrl}/api/auth/login`,
    { username, password },
    { jar, headers, redirects: 0 },
  )

  expect(`${side}: login returned 204`, response.status === 204)

  // Spring issues a fresh CSRF token after authentication.
  return { jar, headers: getCsrf(jar, side) }
}

function playMove(player, gameId, from, to) {
  const response = http.post(
    `${baseUrl}/api/games/${gameId}/moves`,
    JSON.stringify({ from, to }),
    {
      jar: player.jar,
      headers: { ...player.headers, 'Content-Type': 'application/json' },
      tags: { name: 'POST /api/games/:id/moves' },
    },
  )

  expect(`${from}-${to}: move accepted`, response.status === 200)
  moveDuration.add(response.timings.duration)
  return response.json()
}

export default function () {
  const white = login('White', __ENV.WHITE_USERNAME, __ENV.WHITE_PASSWORD)
  const black = login('Black', __ENV.BLACK_USERNAME, __ENV.BLACK_PASSWORD)

  const created = http.post(`${baseUrl}/api/games`, null, white)
  expect('Create returned 201', created.status === 201)

  const game = created.json()
  expect('New game is waiting at version 0',
    game.status === 'WAITING_FOR_OPPONENT' && game.version === 0)

  const joined = http.post(`${baseUrl}/api/games/${game.gameId}/join`, null, {
    ...black,
    tags: { name: 'POST /api/games/:id/join' },
  })
  expect('Join returned 200', joined.status === 200)

  const start = joined.json()
  expect('After join: version 1, White to move',
    start.status === 'IN_PROGRESS' && start.version === 1 && start.currentTurn === 'WHITE')

  const afterWhite = playMove(white, game.gameId, 'e2', 'e4')
  expect('After e4: version 2, Black to move',
    afterWhite.version === 2 && afterWhite.currentTurn === 'BLACK')

  const afterBlack = playMove(black, game.gameId, 'e7', 'e5')
  expect('After e5: version 3, White to move',
    afterBlack.version === 3 && afterBlack.currentTurn === 'WHITE')

  expect('Final board contains both moved pawns',
    afterBlack.pieces.some(p => p.square === 'e4' && p.type === 'PAWN' && p.color === 'WHITE') &&
    afterBlack.pieces.some(p => p.square === 'e5' && p.type === 'PAWN' && p.color === 'BLACK'))
}