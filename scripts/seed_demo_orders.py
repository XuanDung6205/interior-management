"""Create the team's demo orders by calling a running local web app, so stock, money and history stay consistent.

Needs a seeded demo database (`db-init init`) with the web running on it, and DEMO_PASSWORD (read from .env or the environment).
Only talks to localhost and only to a furniture_shop_dev / furniture_shop_test_* runtime. Safe to run again:
each scenario leaves a marker in its order note and is skipped when that marker already exists.

    python scripts/seed_demo_orders.py --base-url http://127.0.0.1:8080
"""
import argparse
from dataclasses import dataclass
import http.cookiejar
import json
import os
from pathlib import Path
import sys
import uuid
from urllib.error import HTTPError, URLError
from urllib.parse import urlencode, urlparse
from urllib.request import HTTPCookieProcessor, Request, build_opener

ENV_FILE = Path(__file__).resolve().parents[1] / ".env"
LOCAL_HOSTS = {"localhost", "127.0.0.1", "::1"}
ADDRESS = {"recipientName": "Khách demo", "phone": "0900000000", "addressLine1": "12 Đường Mẫu",
           "wardName": "Phường 1", "districtName": "Quận 3", "provinceName": "Hồ Chí Minh", "countryCode": "VN"}


@dataclass(frozen=True)
class Scenario:
    code: str
    title: str
    steps: tuple
    coupon: str = ""


# Steps run in order on one COD order. Unpaid COD orders left unconfirmed expire after 24 hours by design,
# so only "cho-xac-nhan" stays in that state.
SCENARIOS = (
    Scenario("cho-xac-nhan", "Đơn COD mới chờ xác nhận", ()),
    Scenario("da-xac-nhan", "Đơn COD đã xác nhận", ("confirm",)),
    Scenario("dang-giao", "Đơn đã xuất kho, đang giao", ("confirm", "dispatch")),
    Scenario("hoan-thanh", "Đơn hoàn thành có đánh giá", ("confirm", "dispatch", "deliver", "collect", "review"), "NEPNHA10"),
    Scenario("tra-hang", "Đơn trả một phần và đã hoàn tiền",
             ("confirm", "dispatch", "deliver", "collect", "return", "refund")),
    Scenario("huy-cho-hoan", "Đơn đã thu tiền rồi hủy, chờ hoàn", ("confirm", "collect", "cancel")),
    Scenario("khach-huy", "Đơn khách hủy khi chưa thu tiền", ("cancel",)),
)
WISHLIST_SIZE = 3


class ApiError(Exception):
    def __init__(self, method, path, status, code):
        super().__init__(f"{method} {path}: HTTP {status} {code}")
        self.status, self.code = status, code


class Api:
    """One signed-in browser-like session: cookie jar plus a fresh CSRF token for every write."""

    def __init__(self, base):
        self.base = base
        self.opener = build_opener(HTTPCookieProcessor(http.cookiejar.CookieJar()))

    def call(self, method, path, body=None, key=None, form=False):
        headers = {"Accept": "application/json"}
        if method != "GET":
            token = self.call("GET", "/csrf")
            headers[token["headerName"]] = token["token"]
        data = None
        if body is not None:
            headers["Content-Type"] = "application/x-www-form-urlencoded" if form else "application/json"
            data = (urlencode(body) if form else json.dumps(body)).encode()
        if key:
            headers["Idempotency-Key"] = key
        request = Request(self.base + "/api" + path, data=data, method=method, headers=headers)
        try:
            with self.opener.open(request, timeout=30) as response:
                payload = response.read()
        except HTTPError as error:
            try:
                code = json.loads(error.read()).get("code", "")
            except ValueError:
                code = ""
            raise ApiError(method, path, error.code, code) from None
        return json.loads(payload) if payload else None

    def login(self, username, password):
        session = self.call("POST", "/session/login", {"username": username, "password": password}, form=True)
        if not session.get("authenticated"):
            raise ValueError("Sign-in failed for the demo account " + username)
        return session


def demo_password(environment, env_file):
    """DEMO_PASSWORD from the environment, otherwise from the project's private .env file."""
    if environment.get("DEMO_PASSWORD"):
        return environment["DEMO_PASSWORD"]
    if not Path(env_file).is_file():
        return ""
    for line in Path(env_file).read_text(encoding="utf-8-sig").splitlines():
        key, separator, value = line.strip().partition("=")
        if separator and key == "DEMO_PASSWORD":
            return value.strip().strip('"')
    return ""


def local_base(url):
    parsed = urlparse(url)
    if parsed.scheme not in {"http", "https"} or parsed.hostname not in LOCAL_HOSTS or parsed.username:
        raise ValueError("The demo password is only sent to a web app on this computer (localhost or 127.0.0.1).")
    return url.rstrip("/")


def require_demo_runtime(api):
    runtime = api.call("GET", "/commerce/runtime")
    if runtime.get("application") != "nep-nha-commerce" or runtime.get("isolatedData") is not True:
        raise ValueError("Refusing to create data: the web app is not connected to a demo or test database.")


def marker(code):
    return f"[DEMO:{code}]"


def note(scenario):
    return f"{marker(scenario.code)} {scenario.title}. Dữ liệu mẫu, không có tiền thật."


def existing_codes(customer):
    """Scenario codes already present among the demo customer's orders."""
    found, page, pages = set(), 0, 1
    while page < pages:
        listing = customer.call("GET", f"/orders?page={page}&size=50")
        pages = listing.get("totalPages", 1)
        for order in listing.get("items", []):
            text = customer.call("GET", f"/orders/{order['id']}").get("customerNote") or ""
            found.update(scenario.code for scenario in SCENARIOS if marker(scenario.code) in text)
        page += 1
    return found


class OrderRun:
    """Drives one scenario through the same endpoints the web pages use."""

    def __init__(self, customer, staff, scenario, variant):
        self.customer, self.staff, self.scenario, self.variant = customer, staff, scenario, variant
        self.order = None
        self.shipment = None
        self.warehouse = None
        self.returned = None

    def place(self):
        self.customer.call("DELETE", "/cart/items")
        cart = self.customer.call("POST", "/cart/items", {"variantId": self.variant["id"], "quantity": 2})
        intent = {"cartId": cart["id"], "shippingAddress": ADDRESS, "paymentMethod": "COD",
                  "assemblyRequested": False, "customerNote": note(self.scenario),
                  "couponCode": self.scenario.coupon or None}
        try:
            quote = self.customer.call("POST", "/checkout/quote", intent)
        except ApiError as error:
            if not error.code.startswith("COUPON_"):
                raise
            intent["couponCode"] = None  # The demo coupon is used up or missing; the order is still useful.
            quote = self.customer.call("POST", "/checkout/quote", intent)
        self.order = self.customer.call("POST", "/checkout/orders",
                                        {**intent, "quoteFingerprint": quote["quoteFingerprint"]}, key=str(uuid.uuid4()))

    def confirm(self):
        self.staff.call("POST", f"/admin/orders/{self.order['id']}/transitions",
                        {"fromStatus": "PENDING_CONFIRMATION", "toStatus": "CONFIRMED", "note": "Xác nhận đơn mẫu"})

    def dispatch(self):
        holds = self.staff.call("GET", f"/admin/inventory/orders/{self.order['id']}/holds")
        self.warehouse = next(item["warehouseId"] for item in holds["holds"] if item["remainingQuantity"] > 0)
        result = self.staff.call("POST", f"/admin/inventory/orders/{self.order['id']}/dispatch",
                                 {"warehouseId": self.warehouse, "carrier": "Giao hàng nội bộ",
                                  "trackingNumber": f"DEMO-{self.order['id']}", "note": "Vận đơn mẫu"},
                                 key=str(uuid.uuid4()))
        self.shipment = result["shipmentId"]

    def deliver(self):
        self.staff.call("POST", f"/admin/inventory/shipments/{self.shipment}/status",
                        {"targetStatus": "DELIVERED", "reason": "Đã giao (dữ liệu mẫu)"}, key=str(uuid.uuid4()))

    def payment(self):
        return self.customer.call("GET", f"/orders/{self.order['id']}/payments")["items"][0]

    def collect(self):
        self.staff.call("POST", f"/admin/payments/{self.payment()['id']}/confirm",
                        {"reference": f"DEMO-THU-{self.order['id']}-{uuid.uuid4().hex[:6]}",
                         "note": "Chứng từ giả cho dữ liệu mẫu", "acknowledged": True})

    def review(self):
        line = next(item for item in self.customer.call("GET", "/reviews/eligible")
                    if item["orderId"] == self.order["id"])
        review = self.customer.call("POST", "/reviews", {
            "orderItemId": line["orderItemId"], "rating": 5, "title": "Rất hài lòng",
            "content": "Hàng đúng mô tả, giao nhanh, lắp vừa không gian. (Đánh giá mẫu)", "imageUrls": []})
        self.staff.call("PATCH", f"/admin/reviews/{review['id']}/moderate",
                        {"status": "APPROVED", "staffReply": "Nếp Nhà cảm ơn bạn đã ủng hộ!"})

    # "return" is a Python keyword, so the step name is mapped to this method.
    def return_goods(self):
        path = f"/orders/{self.order['id']}/returns"
        line = next(item for item in self.customer.call("GET", path)["items"] if item["returnableQuantity"] >= 1)
        self.customer.call("POST", path, {"reason": "Một sản phẩm bị trầy bề mặt (dữ liệu mẫu)",
                                          "items": [{"orderItemId": line["id"], "quantity": 1}]}, key=str(uuid.uuid4()))
        self.returned = self.customer.call("GET", path)["returns"][0]
        self.staff.call("POST", f"/admin/aftercare/returns/{self.returned['id']}/decision",
                        {"decision": "APPROVE", "reason": "Đồng ý nhận lại (dữ liệu mẫu)"})
        self.staff.call("POST", f"/admin/aftercare/returns/{self.returned['id']}/receive", {
            "warehouseId": self.warehouse, "acknowledged": True,
            "items": [{"returnItemId": item["id"], "receivedQuantity": 1, "restockQuantity": 1,
                       "conditionNote": "Kiểm đếm hàng mẫu"} for item in self.returned["items"]]})

    def refund(self):
        created = self.staff.call("POST", f"/admin/orders/{self.order['id']}/refunds", {
            "paymentId": self.payment()["id"], "amount": "100000.00",
            "reason": "Hoàn một phần cho hàng trả (dữ liệu mẫu)", "returnRequestId": self.returned["id"]},
            key=str(uuid.uuid4()))
        self.staff.call("POST", f"/admin/refunds/{created['selectedRefundId']}/confirm",
                        {"reference": f"DEMO-HOAN-{self.order['id']}-{uuid.uuid4().hex[:6]}",
                         "note": "Chứng từ giả cho dữ liệu mẫu", "acknowledged": True})

    def cancel(self):
        self.customer.call("POST", f"/orders/{self.order['id']}/cancel", {"reason": "Đổi ý (dữ liệu mẫu)"})

    def run(self):
        self.place()
        for step in self.scenario.steps:
            getattr(self, "return_goods" if step == "return" else step)()
        return self.order


def pick_variants(customer, count):
    """Different in-stock variants so the scenarios do not compete for the same shelf."""
    items = customer.call("GET", "/commerce/catalog/variants?query=&page=0&size=50")["items"]
    usable = [item for item in items if item["active"] and item["availableQuantity"] >= 2]
    if len(usable) < count:
        raise ValueError("Not enough in-stock demo products. Seed the catalog first.")
    return usable[:count]


def create_missing(customer, staff, done, log):
    pending = [scenario for scenario in SCENARIOS if scenario.code not in done]
    if not pending:
        return []
    created = []
    for scenario, variant in zip(pending, pick_variants(customer, len(pending))):
        order = OrderRun(customer, staff, scenario, variant).run()
        created.append(scenario.code)
        log(f"  + {scenario.title}: {order['orderNumber']}")
    return created


def fill_wishlist(customer):
    if customer.call("GET", "/wishlist"):
        return 0
    products = {item["productId"] for item in pick_variants(customer, WISHLIST_SIZE)}
    for product in sorted(products):
        customer.call("POST", f"/wishlist/{product}")
    return len(products)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--base-url", default="http://127.0.0.1:8080")
    parser.add_argument("--customer", default="customer")
    parser.add_argument("--staff", default="admin")
    args = parser.parse_args()
    try:
        base = local_base(args.base_url)
        password = demo_password(os.environ, ENV_FILE)
        if not password:
            raise ValueError("Add DEMO_PASSWORD (the demo accounts' password) to .env or the environment.")
        customer, staff = Api(base), Api(base)
        require_demo_runtime(customer)
        customer.login(args.customer, password)
        staff.login(args.staff, password)
        done = existing_codes(customer)
        print(f"Demo orders already present: {len(done)}/{len(SCENARIOS)}", flush=True)
        created = create_missing(customer, staff, done, lambda line: print(line, flush=True))
        wished = fill_wishlist(customer)
        print(f"Done: {len(created)} orders created, {wished} wishlist products added.")
        return 0
    except (ValueError, ApiError, URLError, StopIteration) as error:
        # Messages contain paths and error codes only; never the password.
        print("Demo orders failed: " + str(error), file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
