mod auth;
mod launch;
mod versions;
use serde::Serialize;
use sysinfo::System;

#[derive(Serialize)]
struct Recommendation { cores: usize, total_gb: u64, ram_mb: u64, jvm_args: Vec<String>, mods: Vec<&'static str> }

/// Stage 8 preview: detect hardware, recommend RAM + JVM flags.
#[tauri::command]
fn recommend_settings() -> Recommendation {
    let mut sys = System::new();
    sys.refresh_memory();
    sys.refresh_cpu();
    let total_gb = sys.total_memory() / 1_073_741_824;
    let ram_mb = ((total_gb / 2).clamp(2, 8)) * 1024;
    let jvm_args = vec![
        format!("-Xms{}M", ram_mb / 2), format!("-Xmx{}M", ram_mb),
        "-XX:+UseG1GC".into(), "-XX:MaxGCPauseMillis=50".into(),
        "-XX:+ParallelRefProcEnabled".into(), "-XX:+UseStringDeduplication".into(),
    ];
    Recommendation { cores: sys.cpus().len(), total_gb, ram_mb, jvm_args,
        mods: vec!["sodium", "lithium", "ferrite-core"] }
}

fn main() {
    tauri::Builder::default()
        .manage(auth::Session::default())
        .invoke_handler(tauri::generate_handler![recommend_settings, versions::list_versions, versions::install_version, auth::login_start, auth::login_finish, auth::login_silent, auth::logout, launch::launch, launch::get_modules, launch::set_module])
        .run(tauri::generate_context!())
        .expect("failed to run VOID");
}
