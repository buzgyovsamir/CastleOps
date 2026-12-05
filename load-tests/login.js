import http from 'k6/http'
import { check, sleep } from 'k6'
import { Trend } from 'k6/metrics'

const loginDuration = new Trend('login_duration', true)
const baseUrl = __ENV.BASE_URL || 'http://host.docker.internal:8081'

export const options = {
  vus: Number(__ENV.VUS || 1),
  duration: '30s',
  thresholds: {
    checks: ['rate==1'],
  },
}

export default function () {
  const csrfResponse = http.get(`${baseUrl}/api/auth/csrf`)
  const csrfReady = check(csrfResponse, {
    'CSRF endpoint returned 200': response => response.status === 200,
  })

  if (!csrfReady) {
    sleep(1)
    return
  }

  const { headerName, token } = csrfResponse.json()
  const loginResponse = http.post(
    `${baseUrl}/api/auth/login`,
    {
      username: __ENV.TEST_USERNAME,
      password: __ENV.TEST_PASSWORD,
    },
    {
      headers: { [headerName]: token },
      redirects: 0,
    },
  )

  loginDuration.add(loginResponse.timings.duration)
  check(loginResponse, {
    'login returned 204': response => response.status === 204,
  })

  sleep(1)
}