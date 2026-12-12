//! A path parameter is one percent-encoded segment of a raw request, whatever characters it holds.

use std::collections::HashMap;

use wirespec_petstore::generated::endpoint::get_user_by_name;
use wirespec_petstore::generated::wirespec::{RawRequest, WirespecError};
use wirespec_petstore::serialization::Json;

use get_user_by_name::GetUserByName;

#[test]
fn a_path_parameter_is_one_percent_encoded_segment() {
    let request = get_user_by_name::Request::new("a/b c?d%é".into());

    let raw = GetUserByName::to_raw_request(&Json, request);

    assert_eq!(raw.path, ["user", "a%2Fb%20c%3Fd%25%C3%A9"]);
    assert_eq!(
        GetUserByName::from_raw_request(&Json, raw).map(|request| request.path.username),
        Ok("a/b c?d%é".into())
    );
}

#[test]
fn a_segment_that_is_not_percent_encoded_does_not_read() {
    let raw = RawRequest {
        method: "GET".into(),
        path: vec!["user".into(), "%zz".into()],
        queries: HashMap::new(),
        headers: HashMap::new(),
        body: None,
    };

    assert!(matches!(
        GetUserByName::from_raw_request(&Json, raw),
        Err(WirespecError::Deserialization(_))
    ));
}
