"""The demo-order script must only touch a local demo database and never repeat a scenario."""
from pathlib import Path
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "scripts"))
import seed_demo_orders as demo


class FakeApi:
    def __init__(self, isolated=True, notes=()):
        self.isolated, self.notes, self.calls = isolated, list(notes), []

    def call(self, method, path, body=None, key=None):
        self.calls.append((method, path))
        if path == "/commerce/runtime":
            return {"application": "nep-nha-commerce", "isolatedData": self.isolated}
        if path.startswith("/orders?"):
            items = [{"id": index + 1} for index, _ in enumerate(self.notes)]
            return {"items": items, "totalPages": 1}
        if path.startswith("/orders/") and method == "GET":
            return {"customerNote": self.notes[int(path.rsplit("/", 1)[1]) - 1]}
        raise AssertionError("unexpected call " + method + " " + path)

    def writes(self):
        return [call for call in self.calls if call[0] != "GET"]


class SeedDemoOrdersTests(unittest.TestCase):
    def test_only_local_addresses_receive_the_demo_password(self):
        for url in ("https://shop.example.com", "http://10.0.0.5:8080", "http://127.0.0.1.example.com"):
            with self.subTest(url=url), self.assertRaises(ValueError):
                demo.local_base(url)
        self.assertEqual("http://127.0.0.1:8086", demo.local_base("http://127.0.0.1:8086/"))
        self.assertEqual("http://localhost:8080", demo.local_base("http://localhost:8080"))

    def test_refuses_a_runtime_that_is_not_a_demo_database(self):
        api = FakeApi(isolated=False)
        with self.assertRaises(ValueError):
            demo.require_demo_runtime(api)
        self.assertEqual([], api.writes())

    def test_every_scenario_has_a_unique_marker_inside_its_order_note(self):
        codes = [scenario.code for scenario in demo.SCENARIOS]
        self.assertEqual(len(codes), len(set(codes)))
        self.assertGreaterEqual(len(codes), 5)
        for scenario in demo.SCENARIOS:
            self.assertIn(demo.marker(scenario.code), demo.note(scenario))
            self.assertLessEqual(len(demo.note(scenario)), 1000)

    def test_existing_markers_are_read_from_the_customer_orders_and_skipped(self):
        notes = [demo.note(scenario) for scenario in demo.SCENARIOS] + ["đơn tự đặt tay", None]
        api = FakeApi(notes=notes)
        done = demo.existing_codes(api)
        self.assertEqual({scenario.code for scenario in demo.SCENARIOS}, done)
        created = demo.create_missing(customer=api, staff=FakeApi(), done=done, log=lambda _: None)
        self.assertEqual([], created)
        self.assertEqual([], api.writes())

    def test_wishlist_is_filled_only_when_empty(self):
        class Wishlist(FakeApi):
            def __init__(self, saved):
                super().__init__()
                self.saved = saved

            def call(self, method, path, body=None, key=None):
                self.calls.append((method, path))
                if path == "/wishlist" and method == "GET":
                    return list(self.saved)
                if path.startswith("/commerce/catalog/variants"):
                    return {"items": [{"id": n, "productId": n, "active": True, "availableQuantity": 5} for n in (1, 2, 3, 4)]}
                if path.startswith("/wishlist/") and method == "POST":
                    return {}
                raise AssertionError("unexpected call " + method + " " + path)

        full = Wishlist(saved=[{"productId": 9}])
        self.assertEqual(0, demo.fill_wishlist(full))
        self.assertEqual([], full.writes())
        empty = Wishlist(saved=[])
        self.assertEqual(3, demo.fill_wishlist(empty))
        self.assertEqual([("POST", "/wishlist/1"), ("POST", "/wishlist/2"), ("POST", "/wishlist/3")], empty.writes())

    def test_password_comes_from_the_environment_or_else_the_env_file(self):
        with tempfile.TemporaryDirectory() as directory:
            file = Path(directory) / ".env"
            self.assertEqual("", demo.demo_password({}, file))
            file.write_text("﻿# local\nDB_PASSWORD=x\nDEMO_PASSWORD=\"from-file-123\"\n", encoding="utf-8")
            self.assertEqual("from-file-123", demo.demo_password({}, file))
            self.assertEqual("from-environment", demo.demo_password({"DEMO_PASSWORD": "from-environment"}, file))


if __name__ == "__main__":
    unittest.main()
