#!/usr/bin/env python3
"""A slow mobile link for a phone on USB, for measurements (tools/dev/measure_map_load.sh): an HTTP proxy (CONNECT for
HTTPS, plain GET for HTTP) on donald that the phone reaches through `adb reverse` and uses as its global proxy
(`settings put global http_proxy 127.0.0.1:PORT`). All connections share ONE link: a down rate, an up rate (bytes are
sent one after the other, like a radio link) and a delay added to every chunk in each direction (half the extra round
trip). Not a perfect mobile network (no loss, no jitter, no radio wake-up), but a reproducible slow one.

  slow_link_proxy.py --port 8899 --down-mbit 10 --up-mbit 3 --rtt-ms 60 [--log FILE]
"""
import argparse
import asyncio
import time


class Link:
    """One direction of the shared link: bytes leave one after the other at [rate] bytes/s."""

    def __init__(self, mbit):
        self.rate = mbit * 1_000_000 / 8
        self.free_at = 0.0
        self.lock = asyncio.Lock()

    async def send(self, n):
        async with self.lock:
            now = time.monotonic()
            start = max(now, self.free_at)
            self.free_at = start + n / self.rate
            wait = self.free_at - now
        if wait > 0:
            await asyncio.sleep(wait)


async def pump(reader, writer, link, delay, stats, key):
    q = asyncio.Queue()

    async def read():
        try:
            while True:
                data = await reader.read(16384)
                await q.put((time.monotonic() + delay, data))
                if not data:
                    return
        except (ConnectionError, asyncio.CancelledError):
            await q.put((0, b""))

    task = asyncio.create_task(read())
    try:
        while True:
            due, data = await q.get()
            if not data:
                break
            d = due - time.monotonic()
            if d > 0:
                await asyncio.sleep(d)
            await link.send(len(data))
            writer.write(data)
            await writer.drain()
            stats[key] += len(data)
    except ConnectionError:
        pass  # expected: one side closed the connection – the pipe ends
    finally:
        task.cancel()
        try:
            writer.close()
        except Exception:  # expected: the other side already closed
            pass


async def handle(cr, cw, args, down, up, log):
    stats = {"down": 0, "up": 0}
    target = "?"
    try:
        head = await cr.readuntil(b"\r\n\r\n")
        line = head.split(b"\r\n", 1)[0].decode("latin-1")
        method, url, _ = line.split(" ", 2)
        if method == "CONNECT":
            host, port = url.rsplit(":", 1)
            target = url
            sr, sw = await asyncio.open_connection(host, int(port))
            cw.write(b"HTTP/1.1 200 Connection established\r\n\r\n")
            await cw.drain()
            first = b""
        else:
            rest = url.split("://", 1)[1]
            hostport, _, path = rest.partition("/")
            host, _, port = hostport.partition(":")
            target = hostport
            sr, sw = await asyncio.open_connection(host, int(port or 80))
            first = head.replace(url.encode(), b"/" + path.encode(), 1)
        t0 = time.monotonic()
        if first:
            await up.send(len(first))
            sw.write(first)
        half = args.rtt_ms / 2000.0
        await asyncio.gather(pump(cr, sw, up, half, stats, "up"), pump(sr, cw, down, half, stats, "down"))
        if log:
            log.write(f"{time.strftime('%H:%M:%S')} {target} down={stats['down']} up={stats['up']} s={time.monotonic() - t0:.1f}\n")
            log.flush()
    except Exception as e:  # recovers: one failed connection, the proxy goes on
        if log:
            log.write(f"{time.strftime('%H:%M:%S')} {target} error {e!r}\n")
            log.flush()
        try:
            cw.close()
        except Exception:  # expected: already closed
            pass


async def main():
    p = argparse.ArgumentParser()
    p.add_argument("--port", type=int, default=8899)
    p.add_argument("--down-mbit", type=float, default=10)
    p.add_argument("--up-mbit", type=float, default=3)
    p.add_argument("--rtt-ms", type=float, default=60)
    p.add_argument("--log")
    args = p.parse_args()
    down, up = Link(args.down_mbit), Link(args.up_mbit)
    log = open(args.log, "a") if args.log else None
    server = await asyncio.start_server(lambda r, w: handle(r, w, args, down, up, log), "127.0.0.1", args.port)
    async with server:
        await server.serve_forever()


if __name__ == "__main__":
    asyncio.run(main())
