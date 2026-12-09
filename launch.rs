use crate::{auth::Session, versions::{report, root}};
use futures::stream::{self, StreamExt};
use serde_json::Value;
use sha1::{Digest, Sha1};
use std::path::{Path, PathBuf};
use tauri::{AppHandle, Manager, State};

type Job = (String, PathBuf, Option<String>);
fn sha(b: &[u8]) -> String { hex::encode(Sha1::digest(b)) }
fn s<E: std::fmt::Display>(x: E) -> String { x.to_string() }

async fn fetch(url: &str, path: &Path, want: Option<&str>) -> Result<(), String> {
    if path.exists() {
        match want { Some(h) => if sha(&std::fs::read(path).unwrap_or_default()) == h { return Ok(()) }, None => return Ok(()) }
    }
    let fail = |x: reqwest::Error| format!("Download of {url} failed: {x}. Check your connection.");
    let b = reqwest::get(url).await.and_then(|r| r.error_for_status()).map_err(fail)?.bytes().await.map_err(fail)?;
    if let Some(h) = want { if sha(&b) != h { return Err(format!("Checksum mismatch for {url}. Try again.")) } }
    if let Some(p) = path.parent() { std::fs::create_dir_all(p).map_err(s)?; }
    std::fs::write(path, &b).map_err(s)
}

async fn download_all(app: &AppHandle, id: &str, step: &str, jobs: Vec<Job>) -> Result<(), String> {
    let total = jobs.len().max(1);
    let mut done = 0;
    let mut st = stream::iter(jobs.into_iter().map(|(u, p, h)| async move { fetch(&u, &p, h.as_deref()).await })).buffer_unordered(16);
    while let Some(r) = st.next().await {
        r?; done += 1;
        if done % 25 == 0 || done == total { report(app, id, step, (done * 100 / total) as u8); }
    }
    Ok(())
}

fn rules_ok(rules: &Value) -> bool {
    let Some(arr) = rules.as_array() else { return true };
    let arch = if cfg!(target_arch = "aarch64") { "arm64" } else { "x86_64" };
    let mut ok = false;
    for r in arr {
        let applies = match r.get("os") { None => true, Some(o) =>
            o.get("name").map_or(true, |n| n.as_str() == Some("osx"))
            && o.get("arch").map_or(true, |a| a.as_str() == Some(arch)) };
        if applies { ok = r["action"].as_str() == Some("allow"); }
    }
    ok
}
fn mvn(name: &str) -> String {
    let p: Vec<&str> = name.split(':').collect();
    format!("{}/{}/{}/{}-{}.jar", p[0].replace('.', "/"), p[1], p[2], p[1], p[2])
}
fn fabric_dir(r: &Path, id: &str) -> Option<PathBuf> {
    for e in std::fs::read_dir(r.join("versions")).ok()?.flatten() {
        let n = e.file_name().to_string_lossy().to_string();
        if n.starts_with("fabric-loader-") && n.ends_with(&format!("-{id}")) { return Some(e.path()); }
    }
    None
}
fn find_java(dir: &Path) -> Option<PathBuf> {
    for e in std::fs::read_dir(dir).ok()?.flatten() {
        let j = e.path().join("Contents/Home/bin/java");
        if j.exists() { return Some(j); }
    }
    None
}
async fn ensure_java(r: &Path, major: u64) -> Result<PathBuf, String> {
    let dir = r.join("runtime").join(format!("java{major}"));
    if let Some(j) = find_java(&dir) { return Ok(j); }
    std::fs::create_dir_all(&dir).map_err(s)?;
    let arch = if cfg!(target_arch = "aarch64") { "aarch64" } else { "x64" };
    let url = format!("https://api.adoptium.net/v3/binary/latest/{major}/ga/mac/{arch}/jre/hotspot/normal/eclipse");
    let tgz = dir.join("jre.tar.gz");
    fetch(&url, &tgz, None).await?;
    let ok = std::process::Command::new("tar").arg("-xzf").arg(&tgz).arg("-C").arg(&dir).status().map_err(s)?.success();
    let _ = std::fs::remove_file(&tgz);
    if !ok { return Err("Could not unpack Java.".into()); }
    find_java(&dir).ok_or_else(|| "Java installed but was not found.".into())
}

/// Downloads a Fabric-compatible mod from Modrinth, verified by SHA-1.
async fn modrinth(slug: &str, mc: &str, dest: &Path) -> Result<(), String> {
    let url = format!("https://api.modrinth.com/v2/project/{slug}/version?game_versions=%5B%22{mc}%22%5D&loaders=%5B%22fabric%22%5D");
    let v: Value = reqwest::Client::builder().user_agent("VOID-Launcher/0.1").build().map_err(s)?
        .get(url).send().await.map_err(s)?.json().await.map_err(s)?;
    let f = v.get(0).and_then(|x| x["files"].get(0)).ok_or(format!("{slug} has no build for Minecraft {mc} yet."))?;
    let name = f["filename"].as_str().ok_or("Bad Modrinth reply")?;
    fetch(f["url"].as_str().unwrap_or(""), &dest.join(name), f["hashes"]["sha1"].as_str()).await
}

fn bundled_mod(app: &AppHandle) -> Option<PathBuf> {
    let d = app.path().resource_dir().ok()?;
    [d.join("void-mod.jar"), d.join("resources/void-mod.jar")].into_iter().find(|p| p.exists())
}

#[tauri::command]
pub async fn launch(app: AppHandle, session: State<'_, Session>, id: String, fabric: bool, ram_mb: u64) -> Result<String, String> {
    let sess = session.0.lock().unwrap().clone().ok_or("Sign in with Microsoft first (Accounts page).")?;
    let r = root()?;
    let vfile = r.join("versions").join(&id).join(format!("{id}.json"));
    let vj: Value = serde_json::from_str(&std::fs::read_to_string(&vfile)
        .map_err(|_| format!("Minecraft {id} is not installed. Install it on the Versions page."))?).map_err(s)?;
    if vj["arguments"]["game"].as_array().is_none() { return Err("Versions older than 1.13 are not supported yet.".into()); }

    let mut main = vj["mainClass"].as_str().unwrap_or("net.minecraft.client.main.Main").to_string();
    let (mut cp, mut jobs): (Vec<PathBuf>, Vec<Job>) = (vec![], vec![]);
    let libs = r.join("libraries");

    if fabric {
        let fd = fabric_dir(&r, &id).ok_or("Fabric is not installed for this version. Use the Fabric button on the Versions page.")?;
        let fp: Value = serde_json::from_str(&std::fs::read_to_string(fd.join("profile.json")).map_err(s)?).map_err(s)?;
        if let Some(m) = fp["mainClass"].as_str() { main = m.to_string(); }
        for l in fp["libraries"].as_array().into_iter().flatten() {
            let rel = mvn(l["name"].as_str().unwrap_or("a:b:c"));
            let base = l["url"].as_str().unwrap_or("https://repo1.maven.org/maven2/");
            let p = libs.join(&rel);
            jobs.push((format!("{base}{rel}"), p.clone(), None));
            cp.push(p);
        }
    }
    for l in vj["libraries"].as_array().ok_or("Bad version file")? {
        if !rules_ok(&l["rules"]) { continue; }
        let n = l["name"].as_str().unwrap_or("");
        if (cfg!(target_arch = "aarch64") && n.ends_with(":natives-macos")) || (cfg!(target_arch = "x86_64") && n.ends_with("natives-macos-arm64")) { continue; }
        if l.get("natives").is_some() { return Err("Versions older than 1.19 are not supported yet. Pick 1.19 or newer.".into()); }
        if let Some(a) = l["downloads"]["artifact"].as_object() {
            let p = libs.join(a["path"].as_str().unwrap_or(""));
            jobs.push((a["url"].as_str().unwrap_or("").into(), p.clone(), a["sha1"].as_str().map(String::from)));
            cp.push(p);
        }
    }
    cp.push(r.join("versions").join(&id).join(format!("{id}.jar")));
    download_all(&app, &id, "Downloading libraries", jobs).await?;

    let ai = &vj["assetIndex"];
    let aid = ai["id"].as_str().ok_or("Bad version file")?;
    let idx = r.join("assets/indexes").join(format!("{aid}.json"));
    fetch(ai["url"].as_str().unwrap_or(""), &idx, ai["sha1"].as_str()).await?;
    let ij: Value = serde_json::from_str(&std::fs::read_to_string(&idx).map_err(s)?).map_err(s)?;
    let aj: Vec<Job> = ij["objects"].as_object().ok_or("Bad asset index")?.values().filter_map(|o| {
        let h = o["hash"].as_str()?;
        Some((format!("https://resources.download.minecraft.net/{}/{h}", &h[..2]), r.join("assets/objects").join(&h[..2]).join(h), Some(h.to_string())))
    }).collect();
    download_all(&app, &id, "Downloading assets", aj).await?;

    report(&app, &id, "Preparing Java", 90);
    let java = ensure_java(&r, vj["javaVersion"]["majorVersion"].as_u64().unwrap_or(17)).await?;

    let gd = r.join("instances").join(if fabric { format!("{id}-fabric") } else { id.clone() });
    std::fs::create_dir_all(gd.join("logs")).map_err(s)?;
    let mut note = String::new();
    if fabric {
        report(&app, &id, "Installing mods", 95);
        let md = gd.join("mods");
        std::fs::create_dir_all(&md).map_err(s)?;
        modrinth("fabric-api", &id, &md).await?;
        match bundled_mod(&app) {
            Some(j) => { std::fs::copy(j, md.join("void-mod.jar")).map_err(s)?; note = " VOID Menu: press Right Shift in-game.".into(); }
            None => note = " VOID mod jar is not bundled yet (see README).".into(),
        }
    }

    let cps = cp.iter().map(|p| p.to_string_lossy().to_string()).collect::<Vec<_>>().join(":");
    let mut args: Vec<String> = vec![format!("-Xms{}M", ram_mb / 2), format!("-Xmx{ram_mb}M"), "-XstartOnFirstThread".into(),
        "-XX:+UseG1GC".into(), "-XX:MaxGCPauseMillis=50".into(), "-Dminecraft.launcher.brand=VOID".into(),
        "-cp".into(), cps, main];
    let rep = |t: &str| t.replace("${auth_player_name}", &sess.name).replace("${version_name}", &id)
        .replace("${game_directory}", &gd.to_string_lossy()).replace("${assets_root}", &r.join("assets").to_string_lossy())
        .replace("${assets_index_name}", aid).replace("${auth_uuid}", &sess.uuid).replace("${auth_access_token}", &sess.token)
        .replace("${clientid}", "").replace("${auth_xuid}", "").replace("${user_type}", "msa").replace("${version_type}", "release");
    for a in vj["arguments"]["game"].as_array().into_iter().flatten() { if let Some(t) = a.as_str() { args.push(rep(t)); } }

    let log = std::fs::File::create(gd.join("logs/launcher.log")).map_err(s)?;
    std::process::Command::new(java).args(&args).current_dir(&gd)
        .stdout(log.try_clone().map_err(s)?).stderr(log).spawn().map_err(|x| format!("Could not start Java: {x}"))?;
    report(&app, &id, "Launched", 100);
    Ok(format!("Launched Minecraft {id}.{note} Log: instances/{}/logs/launcher.log", gd.file_name().unwrap().to_string_lossy()))
}

fn mod_cfg() -> Result<PathBuf, String> { Ok(root()?.join("instances/1.21.4-fabric/config/void.json")) }

/// Reads the module on/off map from the VOID mod's config.
#[tauri::command]
pub fn get_modules() -> Result<Value, String> {
    let t = std::fs::read_to_string(mod_cfg()?).unwrap_or_default();
    Ok(serde_json::from_str::<Value>(&t).map(|v| v["modules"].clone()).unwrap_or(serde_json::json!({})))
}
/// Writes one module flag; the mod picks it up on next launch.
#[tauri::command]
pub fn set_module(name: String, on: bool) -> Result<(), String> {
    let p = mod_cfg()?;
    let mut v: Value = serde_json::from_str(&std::fs::read_to_string(&p).unwrap_or_default()).unwrap_or(serde_json::json!({}));
    v["modules"][name] = serde_json::json!(on);
    if let Some(d) = p.parent() { std::fs::create_dir_all(d).map_err(s)?; }
    std::fs::write(&p, serde_json::to_string_pretty(&v).map_err(s)?).map_err(s)
}
