"""The agent's tests: parts/link.py."""
import tempfile
import threading
import time
import unittest
import urllib.request
from unittest import mock

from agent_fixture import agent, serve


class QuantumSafeProbe(unittest.TestCase):
    """The probe: ML-KEM alone allowed gets through only where the server speaks it (OpenSSL 3.5+)."""

    def test_probe_against_own_tls_server(self):
        import ssl, socket, threading, subprocess, tempfile, os as _os
        if ssl.OPENSSL_VERSION_INFO < (3, 5):
            self.skipTest("OpenSSL older than 3.5 here")
        d = tempfile.mkdtemp()
        cert, key = _os.path.join(d, "c.pem"), _os.path.join(d, "k.pem")
        subprocess.run(["openssl", "req", "-x509", "-newkey", "ec", "-pkeyopt", "ec_paramgen_curve:prime256v1", "-nodes",
                        "-days", "1", "-subj", "/CN=t", "-keyout", key, "-out", cert], check=True, capture_output=True)
        ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        ctx.load_cert_chain(cert, key)
        srv = socket.socket()
        srv.bind(("127.0.0.1", 0))
        srv.listen()
        port = srv.getsockname()[1]
        def serve():
            for _ in range(2):
                c, _ = srv.accept()
                try:
                    ctx.wrap_socket(c, server_side=True).close()
                except Exception:
                    c.close()
        threading.Thread(target=serve, daemon=True).start()
        with mock.patch.object(agent, "TLS_DIR", d):
            r = agent.pq_probe("127.0.0.1", port)
        self.assertTrue(r.startswith("quantum-safe"), r)

    def test_unreachable(self):
        import tempfile
        with mock.patch.object(agent, "TLS_DIR", tempfile.mkdtemp()):
            self.assertTrue(agent.pq_probe("127.0.0.1", 1).startswith("unreachable"))


class Agent299(unittest.TestCase):
    def test_dripped_headers_end_the_connection(self):
        import socket
        srv = agent.Server(("127.0.0.1", 0), agent.Handler)
        threading.Thread(target=srv.serve_forever, daemon=True).start()
        try:
            with mock.patch.object(agent.Handler, "HEADERS_S", 1):
                s = socket.create_connection(srv.server_address, timeout=5)
                s.sendall(b"GET /health HTTP/1.1\r\n")
                t = time.time()
                for _ in range(6):  # a byte now and then: each read alone is quick enough
                    time.sleep(0.4)
                    try:
                        s.sendall(b"X")
                    except OSError:
                        break
                s.settimeout(3)
                try:
                    got = s.recv(100)
                except OSError:
                    got = b""
                s.close()
            self.assertEqual(got, b"")
            self.assertLess(time.time() - t, 5)
            # A normal request still gets its answer.
            with urllib.request.urlopen("http://%s:%d/health" % srv.server_address, timeout=5) as r:
                self.assertEqual(r.status, 200)
        finally:
            srv.shutdown()
            srv.server_close()


class Agent2910(unittest.TestCase):
    """2.9.10: a burst of connections is taken; an automation without a model never picks a speech model; slow answers are logged."""

    def test_a_burst_of_connections_is_answered_quickly(self):
        srv = agent.Server(("127.0.0.1", 0), agent.Handler)
        threading.Thread(target=srv.serve_forever, daemon=True).start()
        took = []

        def one():
            t = time.time()
            urllib.request.urlopen(f"http://127.0.0.1:{srv.server_address[1]}/health", timeout=20).read()
            took.append(time.time() - t)
        try:
            self.assertGreaterEqual(agent.Server.request_queue_size, 64)
            for _ in range(5):
                ths = [threading.Thread(target=one) for _ in range(14)]  # under the 16 an address may have at once
                [t.start() for t in ths]
                [t.join() for t in ths]
            self.assertEqual(len(took), 70)
            self.assertLess(max(took), 0.9)  # with a queue of 5, some waited a second (and 3, 7, 15 on a network)
        finally:
            srv.shutdown()
            srv.server_close()

    def test_the_encrypted_connection_is_closed_after_the_answer(self):
        """2.9.9 left it open (its timer for slow headers held on to it): the app sent its next request into it and
        waited 15 s for nothing."""
        import socket
        import ssl
        srv = agent.Server(("127.0.0.1", 0), agent.Handler)
        srv.tls = agent.tls_context()
        threading.Thread(target=srv.serve_forever, daemon=True).start()
        c = ssl.create_default_context()
        c.check_hostname, c.verify_mode = False, ssl.CERT_NONE
        try:
            for _ in range(3):
                s = c.wrap_socket(socket.create_connection(srv.server_address, timeout=5))
                s.sendall(b"GET /health HTTP/1.1\r\nHost: x\r\nConnection: keep-alive\r\n\r\n")
                s.settimeout(3)
                got = b""
                try:
                    while True:
                        part = s.recv(4096)
                        if not part:
                            break
                        got += part
                except ssl.SSLError:
                    pass  # closed without a goodbye: closed all the same
                except (socket.timeout, TimeoutError):
                    self.fail("the agent left the connection open after its answer")
                finally:
                    s.close()
                self.assertIn(b'"ok": true', got)
        finally:
            srv.shutdown()
            srv.server_close()
