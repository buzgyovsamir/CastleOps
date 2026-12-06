import http from 'k6/http'
import { check, fail } from 'k6'

const backendA = __ENV.BACKEND_A || 'http://host.docker.internal:8080'
const backendB = __ENV.BACKEND_B || 'http://host.docker.internal:8082'

export const options = {
  vus: 1,
  iterations: 1,
  thresholds: {
    checks: ['rate==1'],
  },
}

function expect(label, condition) {
  if (!check(condition, { [label]: value => value === true })) {
    fail(label)
  }
}

export default function () {
  const username = __ENV.WHITE_USERNAME
  const password = __ENV.WHITE_PASSWORD
  expect('Test credentials are set', Boolean(username && password))
  expect('Backend URLs are distinct', backendA !== backendB)

  const jar = new http.CookieJar()
  const request = { jar, redirects: 0 }

  const csrf = http.get(`${backendA}/api/auth/csrf`, request)
  expect('A returns a CSRF token', csrf.status === 200)
  const { headerName, token } = csrf.json()

  const login = http.post(`${backendA}/api/auth/login`, { username, password }, {
    ...request,
    headers: { [headerName]: token },
  })
  expect('Login through A succeeds', login.status === 204)

  const meA = http.get(`${backendA}/api/auth/me`, request)
  expect('A recognizes the session', meA.status === 200)
  const playerA = meA.json()
  expect('A identifies the test player',
    Boolean(playerA.id) && playerA.username === username)

  const meB = http.get(`${backendB}/api/auth/me`, request)
  expect('B recognizes the session created on A', meB.status === 200)
  const playerB = meB.json()
  expect('Both instances return the same player',
    playerB.id === playerA.id && playerB.username === playerA.username)
}