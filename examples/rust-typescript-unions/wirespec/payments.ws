type Card {
    cardNumber: String,
    holder: String
}

type BankTransfer {
    iban: String
}

type Voucher {
    code: String
}

type PaymentMethod = Card | BankTransfer | Voucher

type PaymentRequest {
    amount: Integer,
    method: PaymentMethod
}

type Payment {
    id: String,
    amount: Integer,
    method: PaymentMethod
}

type Accepted {
    payment: Payment
}

type Declined {
    reason: String
}

type PaymentResult = Accepted | Declined

type PaymentNotFound {
    message: String
}

endpoint Pay POST PaymentRequest /payments -> {
    200 -> PaymentResult
}

endpoint GetPayments GET /payments -> {
    200 -> Payment[]
}

endpoint GetPaymentById GET /payments/{id: String} -> {
    200 -> Payment
    404 -> PaymentNotFound
}
