# Bekleyen özellikler — WEEM 1.0'dan sonra

Kullanıcı kararı (17 Ekim 2026): bu özellikler WEEM 1.0'da **yok**. WEEM tamamen hazır olunca kullanıcıya tek tek sorulur ("şimdi ekleyelim mi?"); onay gelmeden kod yazılmaz. Kapsamın tamamı: `docs/WEEM_PLANI.md` Bölüm 3.

| Kod | Özellik | Ne yapar | Eski kod (başvuru) | Not |
|---|---|---|---|---|
| N7 | Sesli uyarılar | Teklif değeri, batarya %20, sıcaklık | Yeni | — |
| N10 | G3 ekranına harita | WEEM navigasyonu G3 TFT'sinde | Yeni; NB `G3_HCI_2026-10-04.md` | Kullanıcı istedi (27 Kasım, S45); **yazıldı 28 Kasım** (ok/mesafe/süre/sokak, build-24; canlı harita görüntüsü yok). **28 Kasım HCI (Pixel, Segway 6.10.x, veri temizlenip yeniden eşleşme):** SET_PWD artık 32 bayt (`0x5c`, anahtar ad+auth); AUTH anahtarı bunun **ilk 16 baytı**; oturumun tamamı çözüldü. Resmî navigasyon = kart **`0x23`**, komut **`0x71`** (yazma), index'ler: `00` veri `01` (başlat; `0x23` boş yanıt verir) · `03` 18 bayt (LE u32 kalan m, u32 ikinci değer, u16 ×2 aday: dönüş tipi?, 6 bayt 0) · `10` ve `24` NUL sonlu sokak adı · `01` LE u32 kalan m. **Görüntü komutu yok** → canlı harita stok yazılımda yok; önce WEEM'den ok + mesafe + sokak adı. Açık: dönüş kodları ve güncelleme sıklığı (kayıt yalnız 1 güncelleme içeriyor, 43 sn) · **Canlı harita (28 Kasım, kullanıcı: yedek yok, bu dashboard'da):** stok yazılımda görüntü yok → özel dashboard yazılımı gerek. Bilinen: TFT kartı 0x23 (segMod wiki 'ECU 0x23', sürücü st7735 benzeri), BLE IAP komutları 0x07–0x0B (nootnooot), SWD: açılışta kilitli, NRST şaseye (segMod 'ST-Link'); MCU (AT32F415? / Cortex-M33?), RDP, imza: doğrulanmadı. Sıra: kartı aç + çip fotoğrafı → ST-Link ile yalnız bağlan/RDP → tam dump → ancak sonra yazma (kullanıcıya ayrıca sorulur) · **ST-Link'siz yol (28 Kasım):** açık stok DIS dosyası yok (scooterhacking/segMod'da x3 yok); StarCFW/OPENX3 dashboard imajı `FIRM.bin.enc`, anahtar kapalı; telefonda Segway önbelleğinde dosya yok → BLE IAP ile değiştirme anahtarsız kapalı. Kalan yol SWD (ST-Link) · **Kart fotoğrafı (28 Kasım, ekran kaldırılarak):** TI TCAN1044AV (CAN alıcı-verici → dashboard CAN hattında), NS8002 (ses yükselteci/korna), AO3401 MOSFET, JW (Joulwatt) regülatör, 6R8 bobin, 12 pinli ekran FPC; FPC yanında altın yuvarlak test noktaları ve 'TP' baskısı (SWD olabilir, doğrulanmadı). Ana MCU görünmedi (ekran çerçevesinin altında) · **İşlemci (28 Kasım):** kartta metal kapaklı Ninebot **NB-BT100** modülü, FCC ID **2BD7T-IF0001** (fccid.io kılavuzu): Bluetooth SoC, çift çekirdek Cortex-M33 192 MHz, 4 MB flash, 512 KB SRAM, 3,3–5 V; **'UART0 yazma ve hata ayıklama için' = pin 41 RX (GPIO22), pin 42 TX (GPIO23)**, pin 17 RESET (düşükte), SPI0/QSPI pinleri (ekran büyük ihtimalle buradan; doğrulanmadı). Çip BES ailesi olabilir (segMod: BES2600IUC; doğrulanmadı) → ST-Link yerine 3,3 V USB-UART + BES araçları (dldtool/bestool) yolu; okuma/kilit durumu bilinmiyor |

**1.0'a alınan:** Y12 Yol kalitesi öğrenme — kullanıcı kararı 17 Ekim (S3); sıfırdan öğrenir, Ses+/Ses− tuşu yakalama dahil (`WEEM_ISLER.md` A6.11).

**S32 (21 Ekim, A10.5b):** Y13 + Y14 → WEEM 1.1 (A10.4b, **yapıldı** 21 Ekim: `MAP.md` 18); S20 → WEEM 1.1 (A10.4a, **yapıldı** 21 Ekim: `ORDERS.md` 16.7); N7 Sesli uyarılar çıkarıldı (yazılmayacak). Tabloda bekleyen kalmadı.

**Çıkarılan:** N9 Bakım hatırlatıcı (scooter km'sine göre lastik, fren, servis) — kullanıcı kararı, yazılmayacak.

Kullanıcı yeni bir "sonra" isteği verirse bu tabloya eklenir.

**S48 istekleri (10 Aralık 2026, kullanıcı; plan yazılmadı, kullanıcı gece çalıştırmak istiyor):**

| No | Özellik | Ne yapar | Not |
|---|---|---|---|
| S48-1 | Otomatik kabul | Seçilen bölgelerdeki Wolt teklifini kendisi kabul eder (güvenlik kuralları plan 8 S48) | Açık soru: yalnız bölge mi, ek ücret/puan sınırı mı |
| S48-2 | Teklif veri seti otomatik | Vardiya başlayınca kendiliğinden kayda başlar, bütün teklifleri kaydeder, günü kendiliğinden toplar | — |
| S48-3 | Hep arka planda | Uygulama WhatsApp gibi hiç kapanmaz; evden çıkınca vardiya kendiliğinden başlar | S37 ev konumu var; eksikler denetlenecek |
| S48-4 | Kabul zinciri denetimi | Teklif kabul edildi mi, restoran adı/adresi hazır mı, rota açılıyor mu: zincirdeki bütün eksikler tamamlanır | — |
| S48-5 | Yürüyüşle varış | Restorana/müşteriye 50 m kala telefon yürüme algılarsa o dakikadan "restoranda/müşteride" işaretlenir | Cepteki Pixel'in sensörü |
| S48-6 | Yol kalitesi 3 geçiş | Her yol 3 kez geçilince kendi değeri çıkar; değerler en iyi/en kötü yollara göre göreli, daha uç değer gelince yeniden ölçeklenir; 3 geçişten sonra o yol ölçülmez | Elle kalibrasyonun yerine |
| S48-7 | Trafik ışığı bekleme | Haritadaki ışığın yanında 3 sn durunca sayaç başlar, 3'ten sayar | Önce iyiydi, sonra bozuldu (regresyon) |
| S48-8 | Ses kaydı + yazıya dökme | Restoranda ve müşteride varınca kendiliğinden kayıt ve metin; ikisi siparişin klasörüne | Karşı tarafın rızası: yasal risk |
| S48-9 | 500 m'de müşteri bilgisi | Adrese 500 m kala (ışık varsa ışıkta) Wolt'a geçer, müşteri bilgilerini açıp notları gösterir | Çok önemli; hangi telefonda gösterileceği karar ister |
| S48-10 | 1 km'de müşteriye mesaj | "~3 dk sonra oradayım, adresle ilgili not var mı?" gibi otomatik Wolt mesajı | Kullanıcı henüz karar vermedi |
| S48-11 | Siparişler arası kayıt | Sipariş bitince yeni siparişe kadar: konum, saat, gün, ekstra oran, hava, sürülen rota, bekleme, yeni siparişin alındığı yer, nereye ve ücreti | Teklif veri setine girer |
| S48-12 | Bina erişimi | Her sipariş sonunda "scooter binaya girebildi mi?" sorulur; bina yeşil/kırmızı işaretlenir | Binanın altındaki restoranla karışmamalı |
| S48-13 | Nakit bahşiş | Yalnız nakit siparişte "ne kadar aldın?" sorulur; gerçek tutar ve bahşiş siparişe, günün toplam bahşişi | — |
| S48-14 | Başta cüzdan | Vardiya başlayınca "cebinde ne kadar nakit var?" sorulur | — |
| S48-15 | Wolt nakit bakiyesi | Wolt siparişler sayfasındaki bakiye okunur (-10 = alacak, 50 = Wolt'a borç), net kazanca katılır | — |
| S48-16 | Eve dön uyarısı | Harici batarya bitmiş ve ana batarya %50 olunca "eve dön" (Kabul/X); sipariş sonrası Tamam denirse eve dönüş işaretlenir, yolda siparişler arası kayıt toplanır | S46 ve N5 menzil kodu var |
