# Akın

Ortaçağ fantastik temalı, 2D kuşbakışı Android aksiyon oyunu (com.lexi.akin). Saf Kotlin + Android Canvas, oyun motoru ve kütüphane yok.

Görseller piksel arta geçiyor (tema: lanetli krallık, ölüler ordusu). PixelLab'de üretilen kareler `tasarim/pixellab` altında durur ve `tools/pl_atlas.py` ile atlaslara çevrilir. Henüz yenilenmeyen görseller Claude Design tasarımından gelir: `tasarim/svg` içindeki SVG'ler `tools/varliklar.sh` ile PNG'ye çevrilir.

Her push'ta GitHub Actions imzalı APK derler ve sürüm olarak yayınlar; oyun güncellemeyi kendi içinden kurar.
Gerekli secret'lar: AKIN_KEYSTORE_B64, AKIN_KEYSTORE_PASSWORD, AKIN_KEY_ALIAS, AKIN_KEY_PASSWORD.

## Yol haritası

1. İskelet: derleme, güncelleme, oyun döngüsü, arazi, joystick ile yürüyen kahraman (tamam)
2. Dövüş çekirdeği: canavarlar, otomatik vuruş, can, ölüm (tamam)
3. Tecrübe ve seviye: seviye atlama ekranı, ilk yetenekler
4. Elle kullanılan yetenekler ve bekleme süreleri
5. Dalga sistemi, canavar türleri, boss
6. Kalıcı gelişim: altın, ana menü, yükseltme ağacı, kayıt
7. Cila: efektler, ses, titreşim, denge
