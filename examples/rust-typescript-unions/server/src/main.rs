#[rustfmt::skip]
mod generated;
mod payments;
mod routes;
mod serialization;

use actix_web::{App, HttpServer, web};

use crate::payments::Payments;

/// Serves the payments on the port given as the first argument, or on 8080. Port 0 takes any free port, so the address
/// is printed: the tests of the TypeScript client read it to find the server.
#[actix_web::main]
async fn main() -> std::io::Result<()> {
    let port = std::env::args()
        .nth(1)
        .and_then(|port| port.parse().ok())
        .unwrap_or(8080);
    let payments = web::Data::new(Payments::default());
    let server = HttpServer::new(move || {
        App::new()
            .app_data(payments.clone())
            .configure(routes::configure)
    })
    .bind(("127.0.0.1", port))?;
    server
        .addrs()
        .iter()
        .for_each(|address| println!("Payments listening on http://{address}"));
    server.run().await
}
