use serde::Serialize;
use serde_json::{json, Value};
use std::{sync::Mutex, time::Duration};
use tauri::State;

const CLIENT_ID: Option<&str> = option_env!("VOID_MS_CLIENT_ID");
const MS: &str = "https://login.microsoftonline.com/consumers/oauth2/v2.0";

#[derive(Clone, Serialize)]
pub struct Sess { pub name: String, pub uuid: String, #[serde(skip)] pub token: String }
#[derive(Default)]
pub struct Session(pub Mutex<Option<Sess>>);
#[derive(Serialize)]
pub struct DeviceCode { user_code: String, verification_uri: String, device_code: String, interval: u64 }

fn cid() -> Result<&'static str, String> {
    match CLIENT_ID { Some(c) if !c.is_empty() => Ok(c),
        _ => Err("No Microsoft app ID set. Set VOID_MS_CLIENT_ID before building (see README).".into()) }
}
fn e<E: std::fmt::Display>(w: &str) -> impl FnOnce(E) -> String + '_ { move |x| format!("{w} failed: {x}") }
fn keyring() -> Result<keyring::Entry, String> {
    keyring::Entry::new("VOID", "microsoft-refresh-token").map_err(e("Keychain"))
}
async fn post_form(url: String, f: &[(&str, &str)]) -> Result<Value, String> {
    reqwest::Client::new().post(url).form(f).send().await.map_err(e("Microsoft sign-in"))?
        .json().await.map_err(e("Microsoft sign-in"))
}

#[tauri::command]
pub async fn login_start() -> Result<DeviceCode, String> {
    let r = post_form(format!("{MS}/devicecode"),
        &[("client_id", cid()?), ("scope", "XboxLive.signin offline_access")]).await?;
    let g = |k: &str| r[k].as_str().map(String::from).ok_or_else(|| format!(
        "Microsoft refused sign-in: {}", r["error_description"].as_str().unwrap_or("unknown error")));
    let d = DeviceCode { user_code: g("user_code")?, verification_uri: g("verification_uri")?,
        device_code: g("device_code")?, interval: r["interval"].as_u64().unwrap_or(5) };
    let _ = std::process::Command::new("open").arg(&d.verification_uri).spawn();
    Ok(d)
}

#[tauri::command]
pub async fn login_finish(session: State<'_, Session>, device_code: String, interval: u64) -> Result<Sess, String> {
    let mut wait = interval.max(1);
    loop {
        let r = post_form(format!("{MS}/token"), &[
            ("grant_type", "urn:ietf:params:oauth:grant-type:device_code"),
            ("client_id", cid()?), ("device_code", device_code.as_str())]).await?;
        if let Some(t) = r["access_token"].as_str() {
            if let Some(rt) = r["refresh_token"].as_str() { let _ = keyring()?.set_password(rt); }
            let s = chain(t).await?;
            *session.0.lock().unwrap() = Some(s.clone());
            return Ok(s);
        }
        match r["error"].as_str() {
            Some("authorization_pending") => {}
            Some("slow_down") => wait += 5,
            Some(x) => return Err(format!("Sign-in stopped: {}", r["error_description"].as_str().unwrap_or(x))),
            None => return Err("Unexpected reply from Microsoft.".into()),
        }
        tokio::time::sleep(Duration::from_secs(wait)).await;
    }
}

/// Restores the session at startup from the Keychain refresh token.
#[tauri::command]
pub async fn login_silent(session: State<'_, Session>) -> Result<Option<Sess>, String> {
    let Ok(rt) = keyring()?.get_password() else { return Ok(None) };
    let r = post_form(format!("{MS}/token"), &[("grant_type", "refresh_token"), ("client_id", cid()?),
        ("refresh_token", rt.as_str()), ("scope", "XboxLive.signin offline_access")]).await?;
    let Some(t) = r["access_token"].as_str() else { return Ok(None) };
    if let Some(n) = r["refresh_token"].as_str() { let _ = keyring()?.set_password(n); }
    let s = chain(t).await?;
    *session.0.lock().unwrap() = Some(s.clone());
    Ok(Some(s))
}

#[tauri::command]
pub fn logout(session: State<'_, Session>) -> Result<(), String> {
    let _ = keyring()?.delete_password();
    *session.0.lock().unwrap() = None;
    Ok(())
}

async fn chain(ms: &str) -> Result<Sess, String> {
    let c = reqwest::Client::new();
    let xbl: Value = c.post("https://user.auth.xboxlive.com/user/authenticate").json(&json!({
        "Properties": {"AuthMethod": "RPS", "SiteName": "user.auth.xboxlive.com", "RpsTicket": format!("d={ms}")},
        "RelyingParty": "http://auth.xboxlive.com", "TokenType": "JWT"}))
        .send().await.map_err(e("Xbox Live"))?.json().await.map_err(e("Xbox Live"))?;
    let xt = xbl["Token"].as_str().ok_or("Xbox Live sign-in was refused.")?;
    let uhs = xbl["DisplayClaims"]["xui"][0]["uhs"].as_str().ok_or("Xbox Live sign-in was refused.")?;
    let xsts: Value = c.post("https://xsts.auth.xboxlive.com/xsts/authorize").json(&json!({
        "Properties": {"SandboxId": "RETAIL", "UserTokens": [xt]},
        "RelyingParty": "rp://api.minecraftservices.com/", "TokenType": "JWT"}))
        .send().await.map_err(e("Xbox security token"))?.json().await.map_err(e("Xbox security token"))?;
    if let Some(code) = xsts["XErr"].as_u64() {
        return Err(match code {
            2148916233 => "This Microsoft account has no Xbox profile. Create one at xbox.com, then sign in again.",
            2148916238 => "Child accounts must be added to a Microsoft Family by an adult.",
            _ => "Xbox Live denied access to this account." }.into());
    }
    let st = xsts["Token"].as_str().ok_or("Xbox security token missing.")?;
    let mc: Value = c.post("https://api.minecraftservices.com/authentication/login_with_xbox")
        .json(&json!({"identityToken": format!("XBL3.0 x={uhs};{st}")}))
        .send().await.map_err(e("Minecraft login"))?.json().await.map_err(e("Minecraft login"))?;
    let tok = mc["access_token"].as_str().ok_or(
        "Minecraft login was refused. Your Microsoft app ID may still need Mojang approval, or the account has no Java Edition.")?;
    let p: Value = c.get("https://api.minecraftservices.com/minecraft/profile").bearer_auth(tok)
        .send().await.map_err(e("Profile lookup"))?.json().await.map_err(e("Profile lookup"))?;
    let name = p["name"].as_str().ok_or("This account does not own Minecraft Java Edition.")?;
    Ok(Sess { name: name.into(), uuid: p["id"].as_str().unwrap_or("").into(), token: tok.into() })
}
