fn main() {
    // Rebuild when a migration is added or changed (sqlx::migrate! embeds the files at compile time).
    println!("cargo:rerun-if-changed=migrations");
}
