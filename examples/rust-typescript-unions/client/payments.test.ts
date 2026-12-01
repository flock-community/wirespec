import { afterEach, beforeEach, expect, test } from "vitest";
import { Card, BankTransfer, PaymentMethod, Voucher } from "./gen/model";
import { describe, paymentsClient } from "./payments";
import { startServer } from "./server";

const card: Card = { cardNumber: "4111111111111111", holder: "Ada Lovelace" };
const bankTransfer: BankTransfer = { iban: "NL91ABNA0417164300" };
const voucher: Voucher = { code: "WELCOME" };

let server: Awaited<ReturnType<typeof startServer>>;
let payments: ReturnType<typeof paymentsClient>;

beforeEach(async () => {
  server = await startServer();
  payments = paymentsClient(server.url);
});

afterEach(() => server.stop());

const pay = (amount: number, method: PaymentMethod) =>
  payments.pay({ body: { amount, method } }).then((response) => response.body);

test.each([
  ["a card", card],
  ["a bank transfer", bankTransfer],
  ["a voucher", voucher],
])(
  "the server accepts %s and returns it as the same member",
  async (_, method) => {
    expect(await pay(100, method)).toEqual({
      payment: { id: "payment-1", amount: 100, method },
    });
  },
);

test("the server reads the member of the union to decide", async () => {
  expect(await pay(100, { code: "EXPIRED" })).toEqual({
    reason: "Voucher EXPIRED is not valid",
  });
  expect(await pay(0, card)).toEqual({
    reason: "The amount must be more than 0",
  });
});

test("a response body that is a union is one of its members", async () => {
  const accepted = await pay(100, card);
  const declined = await pay(100, { code: "EXPIRED" });

  expect("payment" in accepted && accepted.payment.id).toEqual("payment-1");
  expect("reason" in declined && declined.reason).toEqual(
    "Voucher EXPIRED is not valid",
  );
});

test("a list holds every member of the union", async () => {
  await pay(100, card);
  await pay(200, bankTransfer);
  await pay(300, voucher);

  const response = await payments.getPayments();

  expect(response.status).toEqual(200);
  expect(response.body).toEqual([
    { id: "payment-1", amount: 100, method: card },
    { id: "payment-2", amount: 200, method: bankTransfer },
    { id: "payment-3", amount: 300, method: voucher },
  ]);
  expect(response.body.map((payment) => describe(payment.method))).toEqual([
    "card of Ada Lovelace",
    "bank transfer from NL91ABNA0417164300",
    "voucher WELCOME",
  ]);
});

test("a payment is found by its id", async () => {
  await pay(100, bankTransfer);

  const found = await payments.getPaymentById({ id: "payment-1" });
  const missing = await payments.getPaymentById({ id: "payment-2" });

  expect(found).toMatchObject({
    status: 200,
    body: { id: "payment-1", amount: 100, method: bankTransfer },
  });
  expect(missing).toMatchObject({
    status: 404,
    body: { message: "Payment payment-2 does not exist" },
  });
});

test("the server rejects a method that is no member of the union", async () => {
  const response = await fetch(`${server.url}/payments`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ amount: 100, method: { cash: true } }),
  });

  expect(response.status).toEqual(400);
  expect(await response.text()).toContain("Cannot deserialize");
  expect((await payments.getPayments()).body).toEqual([]);
});
