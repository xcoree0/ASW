# ASW — Android Subsystem for Windows

Root gerektirmeden Android (ARM64) üzerinde Windows uygulamaları. Sanal makine yok: Wine 11 (Hangover) ARM64 olarak çalışır, yalnızca uygulamanın x86/x86_64 kodu çevrilir.

**Durum: deneysel. Henüz derlenip cihazda test edilmedi.**

## Gerekenler
- Android 10+, ARM64
- Ek uygulama gerekmez; ekran ASW içindedir (TigerVNC + yerleşik istemci). Oyunlarda kare hızı sınırlıdır.

## GPU
| GPU | Yol | Sınır |
|---|---|---|
| Adreno | Turnip (Vulkan) + Zink | Model desteğine bağlı |
| Mali / diğer | VirGL → telefonun GLES sürücüsü | Vulkan/DXVK/D3D12 yok, D3D11 sınırlı, daha yavaş |

## Derleme
GitHub'a gönderin; **Actions → APK** çıktısından indirin.

## Sorun giderme
Kayıtlar uygulamanın `files/asw.log` dosyasındadır. Android 12+ arka plan süreçlerini kapatabilir ("phantom process killer"). Bilgisayardan bir kez:

```
adb shell device_config set_sync_disabled_for_tests persistent
adb shell device_config put activity_manager max_phantom_processes 2147483647
adb shell settings put global settings_enable_monitor_phantom_procs false
```

## Kullanılanlar
Wine, Hangover, FEX, proot, proot-distro, mesa-for-android-container, virglrenderer, TigerVNC. Her biri kendi lisansına tabidir.
