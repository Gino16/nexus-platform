"""Run with catalog, inventory, order, payment, and Keycloak running locally."""

import base64
import json
import os
import time
import unittest
from concurrent.futures import ThreadPoolExecutor
from urllib.error import HTTPError
from urllib.parse import urlencode
from urllib.request import Request, urlopen
from uuid import uuid4


CATALOG = os.getenv("CATALOG_URL", "http://localhost:8080/api/v1")
INVENTORY = os.getenv("INVENTORY_URL", "http://localhost:8081/api/v1")
ORDERS = os.getenv("ORDERS_URL", "http://localhost:8082/api/v1")
KEYCLOAK_TOKEN_URL = os.getenv(
    "KEYCLOAK_TOKEN_URL",
    "http://localhost:8180/realms/nexus/protocol/openid-connect/token",
)
KEYCLOAK_CLIENT_ID = os.getenv("KEYCLOAK_CLIENT_ID", "nexus-api")
ADMIN_USERNAME = os.getenv("ADMIN_USERNAME", "admin")
ADMIN_PASSWORD = os.getenv("ADMIN_PASSWORD", "admin123")
CUSTOMER1_USERNAME = os.getenv("CUSTOMER1_USERNAME", "customer1")
CUSTOMER1_PASSWORD = os.getenv("CUSTOMER1_PASSWORD", "customer123")
CUSTOMER2_USERNAME = os.getenv("CUSTOMER2_USERNAME", "customer2")
CUSTOMER2_PASSWORD = os.getenv("CUSTOMER2_PASSWORD", "customer123")


def fetch_token(username, password):
    payload = urlencode({
        "grant_type": "password",
        "client_id": KEYCLOAK_CLIENT_ID,
        "username": username,
        "password": password,
    }).encode()
    request = Request(
        KEYCLOAK_TOKEN_URL,
        payload,
        {"Content-Type": "application/x-www-form-urlencoded"},
        method="POST",
    )
    with urlopen(request, timeout=10) as response:
        return json.loads(response.read().decode())["access_token"]


def jwt_subject(token):
    payload_segment = token.split(".")[1]
    padded = payload_segment + "=" * (-len(payload_segment) % 4)
    payload = json.loads(base64.urlsafe_b64decode(padded).decode())
    return payload["sub"]


class CheckoutIntegrationTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.admin_token = fetch_token(ADMIN_USERNAME, ADMIN_PASSWORD)
        cls.customer1_token = fetch_token(CUSTOMER1_USERNAME, CUSTOMER1_PASSWORD)
        cls.customer1_id = jwt_subject(cls.customer1_token)
        cls.customer2_token = fetch_token(CUSTOMER2_USERNAME, CUSTOMER2_PASSWORD)
        cls.customer2_id = jwt_subject(cls.customer2_token)

    def call(self, base, method, path, status=200, body=None, token=None):
        payload = json.dumps(body).encode() if body is not None else None
        headers = {"Content-Type": "application/json"}
        if token is not None:
            headers["Authorization"] = f"Bearer {token}"
        request = Request(base + path, payload, headers, method=method)
        try:
            response = urlopen(request, timeout=10)
        except HTTPError as error:
            response = error
        with response:
            content = response.read().decode()
            self.assertEqual(response.status, status, f"{method} {path}: {content}")
            return json.loads(content) if content else None

    def stock(self, quantity, price):
        product = self.call(
            CATALOG, "POST", "/products", 201,
            {"name": f"Compra {uuid4()}", "description": "Prueba", "price": price},
            token=self.admin_token,
        )
        self.call(
            INVENTORY, "POST", "/stocks", 201,
            {"productId": product["id"], "quantity": quantity},
            token=self.admin_token,
        )
        return product["id"]

    def submit(self, outcome, *items, token=None, customer_id=None):
        path = f"/orders/{uuid4()}"
        resolved_token = self.customer1_token if token is None else token
        resolved_customer = self.customer1_id if customer_id is None else customer_id
        request = {
            "customerId": resolved_customer,
            "paymentOutcome": outcome,
            "lines": [{"productId": product, "quantity": qty} for product, qty in items],
        }
        self.call(ORDERS, "PUT", path, 202, request, token=resolved_token)
        return path, request

    def terminal(self, path, token=None):
        resolved_token = self.customer1_token if token is None else token
        deadline = time.monotonic() + 20
        while time.monotonic() < deadline:
            order = self.call(ORDERS, "GET", path, token=resolved_token)
            if order["status"] in ("CONFIRMED", "REJECTED"):
                return order
            time.sleep(0.1)
        self.fail(f"{path} did not reach a terminal state")

    def assert_stock(self, product, available):
        stock = self.call(INVENTORY, "GET", f"/stocks/{product}", token=self.admin_token)
        self.assertEqual((stock["available"], stock["reserved"]), (available, 0))

    def test_purchase_confirms_and_preserves_price_snapshot(self):
        first, second = self.stock(10, 12.35), self.stock(5, 2.50)
        path, request = self.submit("APPROVED", (first, 2), (second, 3))
        self.call(
            CATALOG, "PUT", f"/products/{first}", 200,
            {"name": "Precio cambiado", "description": "", "price": 90.00, "active": True},
            token=self.admin_token,
        )
        confirmed = self.terminal(path)
        self.assertEqual(confirmed["status"], "CONFIRMED")
        self.assertEqual(confirmed["total"], 32.20)
        self.assertEqual(
            {line["productId"]: line["unitPrice"] for line in confirmed["lines"]},
            {first: 12.35, second: 2.50},
        )
        request["lines"].reverse()
        self.assertEqual(
            self.call(ORDERS, "PUT", path, 202, request, token=self.customer1_token),
            confirmed,
        )
        request["lines"][0]["quantity"] += 1
        self.call(ORDERS, "PUT", path, 409, request, token=self.customer1_token)
        self.assert_stock(first, 8)
        self.assert_stock(second, 2)

    def test_declined_payment_releases_both_products(self):
        first, second = self.stock(10, 8), self.stock(5, 2)
        path, _ = self.submit("DECLINED", (first, 2), (second, 3))
        order = self.terminal(path)
        self.assertEqual((order["status"], order["rejectionReason"]), ("REJECTED", "PAYMENT_DECLINED"))
        reservation = self.call(
            INVENTORY, "GET", f"/reservations/{order['orderId']}", token=self.admin_token
        )
        self.assertEqual(reservation["status"], "RELEASED")
        self.assert_stock(first, 10)
        self.assert_stock(second, 5)

    def test_insufficient_stock_rejects_without_partial_reservation(self):
        first, second = sorted((self.stock(4, 1), self.stock(4, 2)))
        path, _ = self.submit("APPROVED", (first, 1), (second, 5))
        order = self.terminal(path)
        self.assertEqual(
            (order["status"], order["rejectionReason"]),
            ("REJECTED", "INVENTORY_UNAVAILABLE"),
        )
        self.call(INVENTORY, "GET", f"/reservations/{order['orderId']}", 404, token=self.admin_token)
        self.assert_stock(first, 4)
        self.assert_stock(second, 4)

    def test_simultaneous_orders_cannot_oversell(self):
        product = self.stock(1, 1)
        with ThreadPoolExecutor(max_workers=2) as pool:
            orders = list(pool.map(lambda _: self.submit("APPROVED", (product, 1)), range(2)))
        self.assertCountEqual(
            [self.terminal(path)["status"] for path, _ in orders],
            ["CONFIRMED", "REJECTED"],
        )
        self.assert_stock(product, 0)

    def test_customer_ownership_and_admin_inspection(self):
        product = self.stock(5, 10)
        path, _ = self.submit("APPROVED", (product, 1))
        confirmed = self.terminal(path)
        order_id = confirmed["orderId"]
        self.assertEqual(confirmed["status"], "CONFIRMED")

        self.assertEqual(
            self.call(ORDERS, "GET", f"/orders/{order_id}", 200, token=self.customer1_token)["orderId"],
            order_id,
        )
        customer1_orders = self.call(ORDERS, "GET", "/orders", 200, token=self.customer1_token)
        self.assertIn(order_id, [item["orderId"] for item in customer1_orders["data"]])

        self.call(ORDERS, "GET", f"/orders/{order_id}", 403, token=self.customer2_token)
        self.call(
            ORDERS, "GET", f"/orders?customerId={self.customer1_id}", 403,
            token=self.customer2_token,
        )
        customer2_orders = self.call(ORDERS, "GET", "/orders", 200, token=self.customer2_token)
        self.assertNotIn(order_id, [item["orderId"] for item in customer2_orders["data"]])

        spoofed_request = {
            "customerId": self.customer1_id,
            "paymentOutcome": "APPROVED",
            "lines": [{"productId": product, "quantity": 1}],
        }
        self.call(ORDERS, "PUT", f"/orders/{uuid4()}", 403, spoofed_request, token=self.customer2_token)

        self.assertEqual(
            self.call(ORDERS, "GET", f"/orders/{order_id}", 200, token=self.admin_token)["orderId"],
            order_id,
        )
        admin_filtered = self.call(
            ORDERS, "GET", f"/orders?customerId={self.customer1_id}", 200, token=self.admin_token
        )
        self.assertIn(order_id, [item["orderId"] for item in admin_filtered["data"]])

    def test_unauthorized_and_forbidden_operations_are_rejected(self):
        product_payload = {"name": "Bloqueado", "description": "Sin permiso", "price": 5.00}
        stock_payload = {"productId": str(uuid4()), "quantity": 3}

        self.call(CATALOG, "GET", "/products", 200, token=None)
        self.call(CATALOG, "POST", "/products", 401, product_payload, token=None)
        self.call(CATALOG, "POST", "/products", 403, product_payload, token=self.customer1_token)

        self.call(INVENTORY, "POST", "/stocks", 401, stock_payload, token=None)
        self.call(INVENTORY, "POST", "/stocks", 403, stock_payload, token=self.customer1_token)

        self.call(ORDERS, "GET", "/orders", 401, token=None)
        admin_order = {
            "customerId": jwt_subject(self.admin_token),
            "paymentOutcome": "APPROVED",
            "lines": [{"productId": str(uuid4()), "quantity": 1}],
        }
        self.call(ORDERS, "PUT", f"/orders/{uuid4()}", 403, admin_order, token=self.admin_token)


if __name__ == "__main__":
    unittest.main(verbosity=2)
