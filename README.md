# ASW — Android Subsystem for Windows

Root gerektirmeden Android (ARM64) üzerinde Windows uygulamaları. Sanal makine yok: Wine 11 (Hangover) ARM64 olarak çalışır, yalnızca uygulamanın x86/x86\_64 kodu çevrilir.

**Durum: deneysel. Henüz derlenip cihazda test edilmedi.**

## Gerekenler

* Android 10+, ARM64
* [Termux:X11](https://github.com/termux/termux-x11/releases) uygulaması (ekran için)

## GPU

|GPU|Yol|Sınır|
|-|-|-|
|Adreno|Turnip (Vulkan) + Zink|Model desteğine bağlı|
|Mali / diğer|VirGL → telefonun GLES sürücüsü|Vulkan/DXVK/D3D12 yok, D3D11 sınırlı, daha yavaş|

## Sorun giderme

Kayıtlar uygulamanın `files/asw.log` dosyasındadır. Android 12+ arka plan süreçlerini kapatabilir ("phantom process killer").

## Kullanılanlar

Wine, Hangover, FEX, proot, proot-distro, mesa-for-android-container, virglrenderer, Termux:X11. Her biri kendi lisansına tabidir.

