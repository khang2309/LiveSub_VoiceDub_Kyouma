# Release checklist

- [ ] `git status` chỉ còn thay đổi có chủ đích
- [ ] Không có `.env`, key, token hoặc settings cá nhân
- [ ] `npm --prefix frontend test -- --runInBand` đạt
- [ ] `cargo test --manifest-path rust/livesub-app/Cargo.toml --lib` đạt
- [ ] `cargo check --manifest-path rust/livesub-app/Cargo.toml` đạt
- [ ] `npm --prefix frontend run build` đạt
- [ ] Test trên máy trắng: cài WebView2 offline, tải model, OCR, TTS
- [ ] Tạo SHA-256 cho installer và đưa installer lên GitHub Release (không commit file >100 MB)
- [ ] Push `main` và tạo tag phiên bản
