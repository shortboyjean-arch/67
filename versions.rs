use serde::{Deserialize, Serialize};
use sha1::{Digest, Sha1};
use std::path::PathBuf;
use tauri::{AppHandle, Emitter};

const MANIFEST: &str = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";

#[derive(Deserialize)]
struct Manifest { versions: Vec<Entry> }
#[derive(Deserialize, Serialize, Clone)]
pub struct Entry { id: String, #[serde(rename = "type")] kind: String, url: String }
#[derive(Deserialize)]
struct VersionJson { downloads: Downloads }
#[derive(Deserialize)]
struct Downloads { client: Artifact }
#[derive(Deserialize)]
struct Artifact { sha1: String, url: String }
#[derive(Deserialize)]
struct LoaderEntry { loader: Loader }
#[derive(Deserialize)]
struct Loader { version: String, stable: bool }

#[derive(Serialize, Clone)]
struct Progress { id: String, step: String, pct: u8 }

pub fn root() -> Result<PathBuf, String> {
    let d = dirs::data_dir().ok_or("Could not find Application Support folder")?.join("VOID");
    std::fs::create_dir_all(&d).map_err(|e| format!("Cannot create {}: {e}", d.display()))?;
    Ok(d)
}
fn net<E: std::fmt::Display>(what: &str) -> impl FnOnce(E) -> String + '_ {
    move |e| format!("{what} failed: {e}. Check your internet connection and try again.")
}
pub fn report(app: &AppHandle, id: &str, step: &str, pct: u8) {
    let _ = app.emit("install-progress", Progress { id: id.into(), step: step.into(), pct });
}
async fn manifest() -> Result<Manifest, String> {
    reqwest::get(MANIFEST).await.map_err(net("Version list"))?
        .json().await.map_err(net("Reading version list"))
}

/// Lists release versions (newest first, as Mojang orders them).
#[tauri::command]
pub async fn list_versions() -> Result<Vec<Entry>, String> {
    Ok(manifest().await?.versions.into_iter().filter(|v| v.kind == "release").collect())
}

/// Downloads the client jar, verifies SHA-1, optionally adds the Fabric profile.
#[tauri::command]
pub async fn install_version(app: AppHandle, id: String, fabric: bool) -> Result<String, String> {
    report(&app, &id, "Finding version", 5);
    let entry = manifest().await?.versions.into_iter().find(|v| v.id == id)
        .ok_or(format!("Minecraft {id} does not exist in Mojang's list."))?;
    let meta: serde_json::Value = reqwest::get(&entry.url).await.map_err(net("Version info"))?
        .json().await.map_err(net("Reading version info"))?;
    let vj: VersionJson = serde_json::from_value(meta.clone()).map_err(|e| e.to_string())?;

    let dir = root()?.join("versions").join(&id);
    std::fs::create_dir_all(&dir).map_err(|e| e.to_string())?;
    std::fs::write(dir.join(format!("{id}.json")), meta.to_string()).map_err(|e| e.to_string())?;

    report(&app, &id, "Downloading game", 20);
    let bytes = reqwest::get(&vj.downloads.client.url).await.map_err(net("Game download"))?
        .bytes().await.map_err(net("Game download"))?;
    report(&app, &id, "Verifying", 70);
    if hex::encode(Sha1::digest(&bytes)) != vj.downloads.client.sha1 {
        return Err("Download is corrupted (checksum mismatch). Nothing was installed; try again.".into());
    }
    std::fs::write(dir.join(format!("{id}.jar")), &bytes).map_err(|e| e.to_string())?;

    if fabric {
        report(&app, &id, "Installing Fabric", 85);
        let url = format!("https://meta.fabricmc.net/v2/versions/loader/{id}");
        let loaders: Vec<LoaderEntry> = reqwest::get(&url).await.map_err(net("Fabric lookup"))?
            .json().await.map_err(net("Reading Fabric list"))?;
        let l = loaders.iter().find(|l| l.loader.stable)
            .ok_or(format!("Fabric does not support Minecraft {id} yet."))?;
        let purl = format!("{url}/{}/profile/json", l.loader.version);
        let profile = reqwest::get(&purl).await.map_err(net("Fabric profile"))?
            .text().await.map_err(net("Fabric profile"))?;
        let fdir = root()?.join("versions").join(format!("fabric-loader-{}-{id}", l.loader.version));
        std::fs::create_dir_all(&fdir).map_err(|e| e.to_string())?;
        std::fs::write(fdir.join("profile.json"), profile).map_err(|e| e.to_string())?;
    }
    report(&app, &id, "Done", 100);
    Ok(format!("Minecraft {id} installed"))
}
