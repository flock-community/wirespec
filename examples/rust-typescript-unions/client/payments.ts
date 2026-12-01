import { wirespecFetchIr } from "@flock/wirespec/fetch";
import { wirespecSerialization } from "@flock/wirespec/serialization";
import { client } from "./gen/Client";
import { PaymentMethod } from "./gen/model";

export const paymentsClient = (baseUrl: string) =>
  client(wirespecSerialization, {
    transport: (request) =>
      wirespecFetchIr(request, (path, init) =>
        fetch(`${baseUrl}${path}`, init),
      ),
  });

// A union of the contract is a TypeScript union without a property that names the member, so a
// property only one member has tells them apart.
export const describe = (method: PaymentMethod): string =>
  "cardNumber" in method
    ? `card of ${method.holder}`
    : "iban" in method
      ? `bank transfer from ${method.iban}`
      : `voucher ${method.code}`;
