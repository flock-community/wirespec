//! The payments: the typed `Handler` of every endpoint.
//!
//! A union of the contract is a Rust enum with one variant per member, so a `match` on it has to handle every member.

use std::sync::Mutex;

use crate::generated::endpoint::{get_payment_by_id, get_payments, pay};
use crate::generated::model::{
    accepted::Accepted, declined::Declined, payment::Payment, payment_method::PaymentMethod,
    payment_not_found::PaymentNotFound, payment_request::PaymentRequest,
    payment_result::PaymentResult,
};

const VOUCHER: &str = "WELCOME";

#[derive(Default)]
pub struct Payments {
    accepted: Mutex<Vec<Payment>>,
}

impl Payments {
    fn accept(&self, request: PaymentRequest) -> Payment {
        let mut accepted = self.accepted.lock().unwrap();
        let payment = Payment {
            id: format!("payment-{}", accepted.len() + 1),
            amount: request.amount,
            method: request.method,
        };
        accepted.push(payment.clone());
        payment
    }
}

impl pay::Pay::Handler for Payments {
    async fn pay(&self, request: pay::Request) -> pay::Response {
        let result = match reason_to_decline(&request.body) {
            Some(reason) => PaymentResult::Declined(Declined { reason }),
            None => PaymentResult::Accepted(Accepted {
                payment: self.accept(request.body),
            }),
        };
        pay::Response200::new(result).into()
    }
}

impl get_payments::GetPayments::Handler for Payments {
    async fn get_payments(&self, _: get_payments::Request) -> get_payments::Response {
        get_payments::Response200::new(self.accepted.lock().unwrap().clone()).into()
    }
}

impl get_payment_by_id::GetPaymentById::Handler for Payments {
    async fn get_payment_by_id(
        &self,
        request: get_payment_by_id::Request,
    ) -> get_payment_by_id::Response {
        let id = request.path.id;
        let payment = self
            .accepted
            .lock()
            .unwrap()
            .iter()
            .find(|payment| payment.id == id)
            .cloned();
        match payment {
            Some(payment) => get_payment_by_id::Response200::new(payment).into(),
            None => get_payment_by_id::Response404::new(PaymentNotFound {
                message: format!("Payment {id} does not exist"),
            })
            .into(),
        }
    }
}

fn reason_to_decline(request: &PaymentRequest) -> Option<String> {
    match &request.method {
        _ if request.amount <= 0 => Some("The amount must be more than 0".to_string()),
        PaymentMethod::Voucher(voucher) if voucher.code != VOUCHER => {
            Some(format!("Voucher {} is not valid", voucher.code))
        }
        PaymentMethod::Card(_) | PaymentMethod::BankTransfer(_) | PaymentMethod::Voucher(_) => None,
    }
}
