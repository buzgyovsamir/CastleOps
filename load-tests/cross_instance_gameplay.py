import json
import os
import subprocess
from contextlib import ExitStack, closing
from time import monotonic
from urllib.parse import urlsplit

import requests
import websocket


BACKEND_A = os.getenv("BACKEND_A", "http://localhost:8080").rstrip("/")
BACKEND_B = os.getenv("BACKEND_B", "http://localhost:8082").rstrip("/")
TIMEOUT = 10


def request(session, method, url, expected, **kwargs):
    response = session.request(
        method, url, timeout=TIMEOUT, allow_redirects=False, **kwargs
    )
    if response.status_code != expected:
        raise RuntimeError(
            f"{method} {url}: expected HTTP {expected}, got {response.status_code}"
        )
    return response


def refresh_csrf(session, base):
    token = request(session, "GET", f"{base}/api/auth/csrf", 200).json()
    session.headers[token["headerName"]] = token["token"]


def login(session, base, side):
    refresh_csrf(session, base)
    request(session, "POST", f"{base}/api/auth/login", 204, data={
        "username": os.environ[f"{side}_USERNAME"],
        "password": os.environ[f"{side}_PASSWORD"],
    })
    refresh_csrf(session, base)


def read_frame(socket, deadline):
    while True:
        remaining = deadline - monotonic()
        if remaining <= 0:
            raise TimeoutError("Timed out waiting for a STOMP frame")

        socket.settimeout(remaining)
        raw = socket.recv()
        if not raw:
            raise ConnectionError("WebSocket closed before the expected update")

        if isinstance(raw, bytes):
            raw = raw.decode("utf-8")

        frame = raw.replace("\r\n", "\n").lstrip("\n")
        if not frame:
            continue

        headers, _, body = frame.partition("\n\n")
        command = headers.split("\n", 1)[0]
        if command == "ERROR":
            raise RuntimeError(f"STOMP error: {headers}")

        return command, body.removesuffix("\0")


def subscribe(stack, base, session, game_id):
    endpoint = urlsplit(base)
    scheme = "wss" if endpoint.scheme == "https" else "ws"
    cookie = requests.cookies.get_cookie_header(
        session.cookies, requests.Request("GET", f"{base}/ws").prepare()
    )
    socket = stack.enter_context(closing(websocket.create_connection(
        f"{scheme}://{endpoint.netloc}/ws",
        subprotocols=["v12.stomp"],
        cookie=cookie,
        timeout=TIMEOUT,
    )))
    socket.send(
        f"CONNECT\naccept-version:1.2\nhost:{endpoint.hostname}\n"
        "heart-beat:0,0\n\n\0"
    )
    command, _ = read_frame(socket, monotonic() + TIMEOUT)
    if command != "CONNECTED":
        raise RuntimeError(f"Expected CONNECTED from {base}, got {command}")

    socket.send(
        f"SUBSCRIBE\nid:game\ndestination:/topic/games/{game_id}\n"
        "ack:auto\n\n\0"
    )
    return socket


def wait_for_version(socket, game_id, version, timeout=TIMEOUT):
    deadline = monotonic() + timeout
    while True:
        command, body = read_frame(socket, deadline)
        if command != "MESSAGE":
            continue

        game = json.loads(body)
        if game["gameId"] != game_id:
            raise AssertionError(f"Received an update for another game: {game['gameId']}")
        if game["version"] == version:
            return game
        if game["version"] > version:
            raise AssertionError(f"Expected version {version}, got {game['version']}")


def await_subscriptions(sockets, initial_game):
    # Replay the existing version 0 until both subscriptions can receive it.
    # This avoids racing SUBSCRIBE against the first real game event.
    pending = dict(sockets)
    deadline = monotonic() + TIMEOUT
    while pending and monotonic() < deadline:
        subprocess.run(
            ["docker", "compose", "exec", "-T", "redis", "redis-cli",
             "-x", "PUBLISH", "castleops:game-updates"],
            input=json.dumps(initial_game),
            text=True,
            stdout=subprocess.DEVNULL,
            check=True,
            timeout=TIMEOUT,
        )
        for name, socket in list(pending.items()):
            try:
                wait_for_version(socket, initial_game["gameId"], 0, timeout=0.5)
            except (TimeoutError, websocket.WebSocketTimeoutException):
                continue
            del pending[name]

    if pending:
        raise TimeoutError(f"Subscriptions did not become ready: {', '.join(pending)}")


def play_and_verify(session, game_url, receiver, game_id, start, end, color, version):
    request(session, "POST", f"{game_url}/moves", 200, json={"from": start, "to": end})

    game = wait_for_version(receiver, game_id, version)
    board = {piece["square"]: piece for piece in game["pieces"]}
    pawn = board.get(end)
    if start in board or not pawn or pawn["type"] != "PAWN" or pawn["color"] != color:
        raise AssertionError(f"Unexpected board after {start}-{end}")

    print(f"PASS: opposite backend delivered {start}-{end}, version {version}")


def main():
    if BACKEND_A == BACKEND_B:
        raise ValueError("BACKEND_A and BACKEND_B must be distinct")

    with ExitStack() as stack:
        white = stack.enter_context(requests.Session())
        black = stack.enter_context(requests.Session())
        login(white, BACKEND_A, "WHITE")
        login(black, BACKEND_B, "BLACK")

        game = request(white, "POST", f"{BACKEND_A}/api/games", 201).json()
        game_id = game["gameId"]
        if game["version"] != 0:
            raise AssertionError("Expected a new game at version 0")

        white_socket = subscribe(stack, BACKEND_A, white, game_id)
        black_socket = subscribe(stack, BACKEND_B, black, game_id)
        await_subscriptions({"A": white_socket, "B": black_socket}, game)

        game_a = f"{BACKEND_A}/api/games/{game_id}"
        game_b = f"{BACKEND_B}/api/games/{game_id}"
        request(black, "POST", f"{game_b}/join", 200)
        wait_for_version(white_socket, game_id, 1)
        print("PASS: A received Black's join through B")

        play_and_verify(white, game_a, black_socket, game_id, "e2", "e4", "WHITE", 2)
        play_and_verify(black, game_b, white_socket, game_id, "e7", "e5", "BLACK", 3)


if __name__ == "__main__":
    main()