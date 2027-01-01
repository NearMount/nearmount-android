# NearMount Android — Herkese Açık Dağıtım

Android sürümleri `NearMount/nearmount-android` deposundan yayınlanır.

```text
public/
├── README.md
├── manifest.json
├── latest/manifest.json
└── releases/0.1.1/
    ├── RELEASE_NOTES.md
    ├── manifest.json
    ├── android/
    │   ├── NearMount-0.1.1.apk
    │   └── SHA256SUMS.txt
    └── licenses/
        └── LICENSE.txt           NearMount · MIT · Metin Altıkardeş
```

`tools/publish-public.ps1 -Version <sürüm>` çıktıları `dist/android` içinden yukarıdaki ağaca taşır, SHA-256 toplamını ve manifesti üretir.

Doğrulama:
```bash
sha256sum -c SHA256SUMS.txt
```
