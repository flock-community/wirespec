use tokio::task::JoinHandle;
use wirespec_petstore::generated::client::Client;
use wirespec_petstore::generated::endpoint::get_pet_by_id::{
    self, GetPetById::Call, GetPetById::Handler,
};
use wirespec_petstore::generated::model::pet::Pet;
use wirespec_petstore::generated::wirespec::WirespecError;
use wirespec_petstore::serialization::Json;
use wirespec_petstore::transportation::Http;

struct Pets;

impl Handler for Pets {
    async fn get_pet_by_id(&self, _: get_pet_by_id::Request) -> get_pet_by_id::Response {
        get_pet_by_id::Response200::new(Pet::default()).into()
    }
}

fn serve(handler: impl Handler + Send + 'static) -> JoinHandle<get_pet_by_id::Response> {
    tokio::spawn(async move { handler.get_pet_by_id(get_pet_by_id::Request::new(1)).await })
}

fn call(
    client: impl Call + Send + 'static,
) -> JoinHandle<Result<get_pet_by_id::Response, WirespecError>> {
    tokio::spawn(async move { client.get_pet_by_id(1).await })
}

#[tokio::test]
async fn handlers_and_calls_can_be_spawned() {
    let served = serve(Pets);
    let called = call(Client {
        serialization: Json,
        transportation: Http::new("http://127.0.0.1:1"),
    });
    assert!(matches!(
        served.await.unwrap(),
        get_pet_by_id::Response::Response200(_)
    ));
    assert!(called.await.unwrap().is_err());
}
