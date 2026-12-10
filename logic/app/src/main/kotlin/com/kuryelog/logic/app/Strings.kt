package com.kuryelog.logic.app

import com.kuryelog.logic.core.Bilingual
/**
 * Kabuk metinleri, iki dil yan yana (G3). Her giriş iki dili birlikte taşır; eksik çeviri derlenmez.
 * Ekrana giden metin burada olmalı; `:app` kaynağında düz Türkçe/Azerice metin testle yakalanır.
 */
enum class Text(override val tr: String, override val az: String) : Bilingual {
    TAB_MAP("Harita", "Xəritə"),
    TAB_ORDERS("Siparişler", "Sifarişlər"),
    TAB_SCOOTER("Scooter", "Scooter"),
    TAB_REMOTE("Uzaktan", "Uzaqdan"),
    TAB_MORE("Daha fazla", "Daha çox"),

    PLACEHOLDER_COMING("Bu ekran sonraki aşamada gelecek", "Bu ekran növbəti mərhələdə gələcək"),
    PLACEHOLDER_COUNTER("Sekme durumu denemesi: %d", "Tab vəziyyəti yoxlaması: %d"),

    SETTINGS_TITLE("Ayarlar", "Ayarlar"),
    SETTINGS_LANGUAGE("Dil", "Dil"),
    SETTINGS_THEME("Tema", "Tema"),
    LANG_TR("Türkçe", "Türkçe"),
    LANG_AZ("Azərbaycanca", "Azərbaycanca"),
    LANG_SYSTEM("Telefon dili", "Telefonun dili"),
    THEME_SYSTEM("Telefonu izle", "Telefona uyğun"),
    THEME_LIGHT("Gündüz", "Gündüz"),
    THEME_DARK("Gece", "Gecə"),
    SETTINGS_ORIENTATION("Ekran yönü", "Ekranın istiqaməti"),
    ORIENTATION_FREE("Serbest", "Sərbəst"),
    ORIENTATION_PORTRAIT("Dikey kilit", "Şaquli kilid"),
    ORIENTATION_LANDSCAPE("Yatay kilit", "Üfüqi kilid"),
    VERSION("Sürüm %s", "Versiya %s"),

    // R20 çökme kartı ve çizilemeyen sekme (CORE.md 4.1; Rawstats metinleri, ad "WEEM").
    CRASH_TITLE("WEEM kapandı · %s", "WEEM bağlandı · %s"),
    CRASH_HINT("Hata metnini kopyalayıp gönderirsen nedeni bulunur.", "Xəta mətnini kopyalayıb göndərsən, səbəbi tapılar."),
    CRASH_COPY("Hata metnini kopyala", "Xəta mətnini kopyala"),
    CRASH_SHARE("Hata metnini paylaş", "Xəta mətnini paylaş"),
    CRASH_HIDE("Gizle", "Gizlət"),
    PAGE_FAILED("Bu sayfa açılamadı", "Bu səhifə açılmadı"),
    ERROR("Hata: ", "Xəta: "),

    // Daha fazla → Kayıtlar (CORE.md 5.3; A2.6 eski Rawstats ZIP'i burada içe aktarılır).
    RECORDS_TITLE("Kayıtlar", "Qeydlər"),
    RECORDS_OPEN("Kayıtlar ve içe aktarma", "Qeydlər və yükləmə"),
    RECORDS_IMPORT_STOP("İçe aktarmadan önce vardiyayı durdur.", "Yükləməzdən əvvəl növbəni dayandır."),
    RECORDS_PREPARING("Hazırlanıyor…", "Hazırlanır…"),
    RECORDS_DAILY("Günlük kayıtlar", "Günlük qeydlər"),
    RECORDS_EMPTY("Henüz kayıt yok.", "Hələ qeyd yoxdur."),
    RECORDS_DAY("%d dosya · %s", "%d fayl · %s"),
    RECORDS_ARCHIVED("Arşivde", "Arxivdə"),
    // R17/R18 yedek ve dışa aktarma (A4.3; RS `renderRecordTools`, `I18n` export_all/share/toast_saved/toast_no_logs). Klasör "WEEM".
    RECORDS_BACKUP("Yedek", "Ehtiyat"),
    RECORDS_EXPORT_ALL("Sipariş kayıtlarını paylaş (.zip)", "Sifariş qeydlərini paylaş (.zip)"),
    // S37: tüm kayıtlar tek ZIP ve Kayıtlar'da scooter kayıtları.
    RECORDS_EXPORT_EVERYTHING("Tüm kayıtlar tek ZIP'te", "Bütün qeydlər bir ZIP-də"),
    RECORDS_EXPORT_EVERYTHING_INFO(
        "Sipariş, scooter ve sürüş kayıtları; her biri içinde kendi ZIP'i. Scooter kaydı sürerken (vardiyada) scooter kısmı atlanır.",
        "Sifariş, skuter və sürüş qeydləri; hər biri içində öz ZIP-i. Skuter qeydi gedərkən (növbədə) skuter hissəsi buraxılır.",
    ),
    RECORDS_SCOOTER("Scooter kayıtları", "Skuter qeydləri"),
    RECORDS_SCOOTER_BUSY("Scooter kaydı sürüyordu; scooter kayıtları bu ZIP'te yok. Vardiya bitince yeniden dışa aktar.",
        "Skuter qeydi gedirdi; skuter qeydləri bu ZIP-də yoxdur. Növbə bitəndən sonra yenidən ixrac et."),
    RECORDS_EXPORT_ANON("Analiz için paylaş (anonim)", "Analiz üçün paylaş (anonim)"),
    RECORDS_EXPORT_ANON_INFO("Analiz için ayrı bir ZIP: müşteri adı, adresi, telefonu, notu ve kapı kodu çıkarılır, sipariş kimlikleri takma ada çevrilir, konumlar yaklaşık 100 m'ye yuvarlanır, WEEM panel satırları silinir. Restoran adı ve adresi, ücret, süre ve km kalır. Tam yedek ayrıca durur ve içe aktarma için o kullanılır.",
        "Analiz üçün ayrıca ZIP: müştərinin adı, ünvanı, telefonu, qeydi və qapı kodu çıxarılır, sifariş identifikatorları təxəllüsə çevrilir, yerlər təxminən 100 m-ə yuvarlaqlaşdırılır, WEEM panel sətirləri silinir. Restoranın adı və ünvanı, ödəniş, müddət və km qalır. Tam ehtiyat ayrıca qalır və idxal üçün o istifadə olunur."),
    RECORDS_DAILY_PACK("Vardiya bitince günlük veri paketi", "Növbə bitəndə gündəlik məlumat paketi"),
    RECORDS_DAILY_PACK_INFO("Günün anonim analiz ZIP'i İndirilenler/WEEM/gunluk klasörüne yazılır; aynı günün sonraki vardiyası dosyayı yeniler. Müşteri bilgisi içermez, telefondan çıkmaz.",
        "Günün anonim analiz ZIP-i Yükləmələr/WEEM/gunluk qovluğuna yazılır; eyni günün növbəti növbəsi faylı yeniləyir. Müştəri məlumatı yoxdur, telefondan çıxmır."),
    RECORDS_SHARE("Kaydı paylaş", "Qeydi paylaş"),
    RECORDS_SAVED("İndirilenler/WEEM klasörüne kaydedildi", "Yükləmələr/WEEM qovluğuna yazıldı"),
    RECORDS_NO_LOGS("Henüz kayıt yok", "Hələ qeyd yoxdur"),
    // N3 şifreli haftalık yedek (A4.3, kullanıcı kararı S22).
    BACKUP_TITLE("Şifreli yedek", "Şifrəli ehtiyat"),
    BACKUP_INFO("Her vardiya bitince o haftanın kayıtları, ayarlar (ev konumun ve harita anahtarların hariç), sipariş veritabanı ve haritanın küçük verisi (yol bilgisi, işaretler, gün raporları, rota kayıtları; sürüş günlükleri hariç) parolayla şifrelenip İndirilenler/WEEM/yedek klasörüne yazılır; bir dosya bir hafta. Parolayı unutursan yedek açılmaz.",
        "Hər növbə bitəndə həmin həftənin qeydləri, ayarlar (ev məkanın və xəritə açarların istisna), sifariş bazası və xəritənin kiçik məlumatı (yol məlumatı, işarələr, gün hesabatları, marşrut qeydləri; sürüş jurnalları istisna) parolla şifrələnib Yükləmələr/WEEM/yedek qovluğuna yazılır; bir fayl bir həftə. Parolu unutsan ehtiyat açılmaz."),
    BACKUP_NO_PASSWORD("Parola yok: otomatik şifreli yedek kapalı.", "Parol yoxdur: avtomatik şifrəli ehtiyat bağlıdır."),
    BACKUP_ON("Otomatik şifreli yedek açık.", "Avtomatik şifrəli ehtiyat açıqdır."),
    BACKUP_SET_PASSWORD("Parola belirle", "Parol təyin et"),
    BACKUP_CHANGE_PASSWORD("Parolayı değiştir", "Parolu dəyiş"),
    BACKUP_PASSWORD("Parola (en az 8 karakter)", "Parol (ən azı 8 simvol)"),
    BACKUP_PASSWORD_AGAIN("Parola (tekrar)", "Parol (təkrar)"),
    BACKUP_PASSWORD_MISMATCH("Parolalar aynı değil ya da 8 karakterden kısa.", "Parollar eyni deyil və ya 8 simvoldan qısadır."),
    BACKUP_NOW("Bu haftayı şimdi yedekle", "Bu həftəni indi ehtiyatla"),
    BACKUP_SAVED("Şifreli yedek İndirilenler/WEEM/yedek klasörüne yazıldı", "Şifrəli ehtiyat Yükləmələr/WEEM/yedek qovluğuna yazıldı"),
    BACKUP_NONE("Henüz şifreli yedek yok.", "Hələ şifrəli ehtiyat yoxdur."),
    BACKUP_EXPORT("Dışa aktar / paylaş", "İxrac et / paylaş"),
    BACKUP_DELETE_WEEK("Uygulamadan sil", "Tətbiqdən sil"),
    BACKUP_DELETE_CONFIRM("Bu haftanın kayıtları telefondan silinir (vardiya açıksa bugün hariç). Şifreli yedek dosyası kalır; gerekirse geri yüklenir.",
        "Bu həftənin qeydləri telefondan silinir (növbə açıqdırsa bu gün istisna). Şifrəli ehtiyat faylı qalır; lazım olsa geri yüklənir."),
    BACKUP_DELETE_AFTER_EXPORT("Önce dışa aktar; sonra uygulamadan silinebilir.", "Əvvəlcə ixrac et; sonra tətbiqdən silinə bilər."),
    BACKUP_RESTORE("Şifreli yedeği geri yükle", "Şifrəli ehtiyatı geri yüklə"),
    BACKUP_RESTORE_DONE("Şifreli yedek geri yüklendi; aynı kayıtlar tekrar sayılmadı, mevcut ayarlar değişmedi.", "Şifrəli ehtiyat geri yükləndi; eyni qeydlər təkrar sayılmadı, mövcud ayarlar dəyişmədi."),
    BACKUP_MAP_RESTART("Harita verisi WEEM yeniden açılınca yüklenir (yalnız telefonda olmayanlar).", "Xəritə məlumatı WEEM yenidən açılanda yüklənir (yalnız telefonda olmayanlar)."),
    BACKUP_RESTART_NOW("Şimdi yeniden başlat", "İndi yenidən başlat"),
    LATER("Sonra", "Sonra"),
    BACKUP_WRONG_PASSWORD("Parola yanlış ya da dosya bozuk.", "Parol yanlışdır və ya fayl zədəlidir."),
    BACK("Geri", "Geri"),
    SAVE("Kaydet", "Yadda saxla"),
    CANCEL("İptal", "Ləğv et"),
    /** Kapat simge düğmesinin ekran okuyucu adı (A10.4d). */
    CLOSE("Kapat", "Bağla"),
    /** Satır menüsü (⋮) simge düğmesinin ekran okuyucu adı (A10.4d). */
    MORE_ACTIONS("Seçenekler", "Seçimlər"),

    // G1 vardiya kartı (CORE.md 1.2; RS `I18n` shift_start/shift_stop).
    SHIFT_STOP("■  Vardiyayı BİTİR", "■  Növbəni BİTİR"),
    /** Haritadaki tek satırlık vardiya kartının düğmesi (S37). */
    SHIFT_START_SHORT("BAŞLAT", "BAŞLAT"),
    SHIFT_ON("Vardiya açık · başlangıç %s", "Növbə açıqdır · başlanğıc %s"),
    SHIFT_OFF("Vardiya kapalı", "Növbə bağlıdır"),
    SHIFT_INTERRUPTED("GPS kaydı durdu; sürdürmek için başlat düğmesine dokun.", "GPS qeydi dayandı; davam etmək üçün başlat düyməsinə toxun."),
    SHIFT_NEEDS_LOCATION("Vardiya kaydı için konum izni gerekli.", "Növbə qeydi üçün məkan icazəsi lazımdır."),

    // G2 ev konumu (CORE.md 2.2; RS ev ekranı metinleri).
    HOME_TITLE("Ev konumu", "Ev məkanı"),
    HOME_OPEN("Ev konumu ve otomatik vardiya", "Ev məkanı və avtomatik növbə"),
    HOME_SAVED("Kayıtlı ev", "Saxlanılmış ev"),
    HOME_NONE("Ev konumu seçilmedi", "Ev məkanı seçilməyib"),
    HOME_UPDATED("Son güncelleme: %s", "Son yenilənmə: %s"),
    HOME_UNKNOWN("bilinmiyor", "bilinmir"),
    HOME_EDIT("Düzenle", "Düzəliş et"),
    HOME_DELETE("Sil", "Sil"),
    HOME_DELETE_ASK("Ev konumunu sil?", "Ev məkanını sil?"),
    HOME_PICK("Ev konumunu seç", "Ev məkanını seç"),
    HOME_USE_CURRENT("Şu anki konumumu kullan", "Hazırkı məkanımı istifadə et"),
    HOME_FROM_MAP("Haritadan seç", "Xəritədən seç"),
    HOME_MEASURING("%d saniye ölçülüyor…", "%d saniyə ölçülür…"),
    HOME_ACCURACY("Doğruluk: ±%s m", "Dəqiqlik: ±%s m"),
    HOME_DRAFT("Seçilen konum · taslak", "Seçilmiş məkan · qaralama"),
    HOME_WARN("Doğruluk %d m'den kötü; daha açık bir yerde yeniden ölçebilirsin.", "Dəqiqlik %d m-dən pisdir; daha açıq yerdə yenidən ölçə bilərsən."),
    HOME_NO_FIX("Güncel konum alınamadı; dışarıda tekrar dene.", "Cari məkan alınmadı; çöldə yenidən cəhd et."),
    HOME_NO_PROVIDER("Konumu açıp tekrar dene.", "Məkanı açıb yenidən cəhd et."),
    HOME_BACKGROUND("Otomatik vardiya için konum iznini \"Her zaman izin ver\" yap.", "Avtomatik növbə üçün məkan icazəsini \"Həmişə icazə ver\" et."),
    HOME_BACKGROUND_BUTTON("İzni aç", "İcazəni aç"),
    HOME_RULE(
        "Ev ayarlıysa: evden kuş uçuşu %d m uzaklaşıp GPS hızı en az %d km/s olunca (art arda iki ölçüm, doğruluk ≤%d m) vardiya kendiliğinden başlar; eve (%d m) dönüp %d saniye yerinde kalınca biter (açık sipariş varken bitmez). Elle başlat/bitir her zaman çalışır. Ev konumu yalnız bu telefonun ayarlarında saklanır; kayıtlara ve dışa aktarmaya yazılmaz.",
        "Ev təyin olunubsa: evdən düz xətt %d m uzaqlaşıb GPS sürəti ən azı %d km/s olanda (ardıcıl iki ölçmə, dəqiqlik ≤%d m) növbə özü başlayır; evə (%d m) qayıdıb %d saniyə yerində qalanda bitir (açıq sifariş varkən bitmir). Əl ilə başlat/bitir həmişə işləyir. Ev məkanı yalnız bu telefonun ayarlarında saxlanılır; qeydlərə və ixraca yazılmır.",
    ),

    // A4.2 Siparişler ayarları (S20 (b); RS "Özel ayarlar") ve net kazanç / günlük hedef (N4, N8).
    MSET_TITLE("Harita ayarları", "Xəritə tənzimləmələri"),
    MSET_OPEN("Harita görünümü, harita verisi, ev konumu, API", "Xəritənin görünüşü, xəritə məlumatları, ev məkanı, API"),
    // S37: Daha fazla'nın yeni satırları.
    ROADINFO_TITLE("Yol bilgileri", "Yol məlumatları"),
    ROADINFO_OPEN("Yol kalitesi, ses tuşları, yollar, sürüş kayıtları", "Yol keyfiyyəti, səs düymələri, yollar, sürüş tarixçəsi"),
    DAILY_TITLE("Hava ve günlük işler", "Hava və gündəlik işlər"),
    DAILY_OPEN("Hava durumu, günlük işler, hatırlatıcılar", "Hava, gündəlik işlər, xatırlatmalar"),
    SSET_OPEN("Panel, yüzen top, bağlantı, tanı", "Panel, üzən top, bağlantı, diaqnostika"),
    OSET_TITLE("Siparişler ayarları", "Sifariş ayarları"),
    OSET_OPEN("Komisyon, ekran, net kazanç, günlük hedef, teklif veri seti", "Komissiya, ekran, xalis qazanc, gündəlik hədəf, təklif məlumat dəsti"),
    OSET_COMMISSION("Filo komisyonları", "Filo komissiyaları"),
    OSET_COMMISSION_NOTE("Teklif fiyatı brüt sayılır; net = brüt − komisyon + bahşiş. Komisyon girilmezse 0 sayılır.", "Təklif qiyməti ümumi sayılır; xalis = ümumi − komissiya + çaypulu. Komissiya daxil edilməsə 0 sayılır."),
    OSET_COMMISSION_ASK("%s komisyonu (yüzde, 0–99,99)", "%s komissiyası (faiz, 0–99,99)"),
    OSET_NO_PLATFORM("İzlenen Wolt ya da Bolt uygulaması yok", "İzlənən Wolt və ya Bolt tətbiqi yoxdur"),
    OSET_SCREEN("Ekran ve kartlar", "Ekran və kartlar"),
    OSET_OVERLAY("Ekran üstü panel görünür", "Ekran üstündəki panel görünür"),
    OSET_RANGE("Menzil uyarısı", "Məsafə xəbərdarlığı"),
    OSET_RANGE_NOTE("Teklif sonrası batarya eve yetmeyebilirse panelde tek satır ve haritada \"eve dön?\" kartı. Bırakış noktası kartta Plus Code ya da koordinatla görünüyorsa ve ev kayıtlıysa çalışır. Kabul yine sende.",
        "Təklifdən sonra batareya evə çatmaya bilərsə paneldə bir sətir və xəritədə \"evə qayıdaq?\" kartı. Çatdırılma nöqtəsi kartda Plus Code və ya koordinatla görünürsə və ev qeyd olunubsa işləyir. Qəbul yenə səndədir."),
    OSET_OCR("Görünür ekran OCR yedeği", "Görünən ekran üçün OCR ehtiyatı"),
    OSET_CARD("Müşteri kartı (ekranın üstünde)", "Müştəri kartı (ekranın yuxarısında)"),
    OSET_BUBBLE("Restoran balonu genişliği", "Restoran balonunun eni"),
    OSET_BUBBLE_ASK("Restoran balonu (ekran genişliğinin yüzdesi)", "Restoran balonu (ekran eninin faizi)"),
    OSET_CARD_SIZE("Müşteri kartı boyutu", "Müştəri kartının ölçüsü"),
    OSET_CARD_SIZE_ASK("Müşteri kartı boyutu (eski kartın yüzdesi)", "Müştəri kartının ölçüsü (köhnə kartın faizi)"),
    OSET_DROPOFF("Müşteri bilgi kartı: kaç metre kala", "Müştəri məlumat kartı: neçə metr qalanda"),
    OSET_DROPOFF_ASK("Müşteriye kalan mesafe (metre)", "Müştəriyə qalan məsafə (metr)"),
    // S48-8: varışta ses kaydı (varsayılan kapalı; açarken tek seferlik uyarı).
    OSET_AUDIO("Varışta ses kaydı", "Çatanda səs yazısı"),
    OSET_AUDIO_RESTAURANT("Restoranda kaydet", "Restoranda səsi yaz"),
    OSET_AUDIO_CUSTOMER("Müşteride kaydet", "Müştəridə səsi yaz"),
    OSET_AUDIO_RETENTION("Saklama süresi (gün)", "Saxlama müddəti (gün)"),
    OSET_AUDIO_RETENTION_ASK("Kayıtlar kaç gün saklansın?", "Yazılar neçə gün saxlansın?"),
    OSET_AUDIO_DELETE("Tüm ses kayıtlarını sil", "Bütün səs yazılarını sil"),
    OSET_AUDIO_DELETE_ASK("Bütün ses kayıtları ve metinleri bu telefondan silinsin mi? Geri alınamaz.", "Bütün səs yazıları və mətnləri bu telefondan silinsin? Geri qaytarılmır."),
    OSET_AUDIO_DELETE_OK("Hepsini sil", "Hamısını sil"),
    OSET_AUDIO_DELETED("%s günlük kayıt silindi", "%s günlük yazı silindi"),
    OSET_AUDIO_NOTE(
        "Restorana ya da müşteriye varınca kendiliğinden kaydeder; alış/teslim, 150 m uzaklaşma ya da 10/5 dakikada biter. Kayıt sürerken bildirim görünür. Metne dökme yalnız telefonda (internetsiz), şarjdayken ya da vardiya bitince. Dosyalar yalnız bu telefonda kalır: dışa aktarma, yedek ve 2. telefona gitmez. Klasör: %s",
        "Restorana və ya müştəriyə çatanda özü yazır; götürmə/təhvil, 150 m uzaqlaşma və ya 10/5 dəqiqədə bitir. Yazı gedəndə bildiriş görünür. Mətnə çevirmə yalnız telefonda (internetsiz), şarjda və ya növbə bitəndə. Fayllar yalnız bu telefonda qalır: ixraca, ehtiyat nüsxəyə və 2-ci telefona getmir. Qovluq: %s",
    ),
    OSET_AUDIO_CONSENT_TITLE("Ses kaydı hakkında", "Səs yazısı haqqında"),
    OSET_AUDIO_CONSENT(
        "Başkalarının sesini kaydetmek bulunduğun ülkede yasayla sınırlı olabilir (ör. karşı tarafın rızası gerekebilir) ve platform kuralları bunu yasaklayabilir. Kayıt yasalarına ve kurallara uymak senin sorumluluğundadır; bu bir hukuki görüş değildir. Kayıtlar yalnız bu telefonda kalır. Açılsın mı?",
        "Başqalarının səsini yazmaq olduğun ölkədə qanunla məhdud ola bilər (məs. qarşı tərəfin razılığı lazım ola bilər) və platforma qaydaları bunu qadağan edə bilər. Yazı qanunlarına və qaydalara əməl etmək sənin məsuliyyətindədir; bu hüquqi rəy deyil. Yazılar yalnız bu telefonda qalır. Açılsın?",
    ),
    OSET_AUDIO_CONSENT_OK("Anladım, aç", "Başa düşdüm, aç"),
    AUDIO_TITLE("Ses kayıtları", "Səs yazıları"),
    AUDIO_RESTAURANT("Restoran kaydı", "Restoran yazısı"),
    AUDIO_CUSTOMER("Müşteri kaydı", "Müştəri yazısı"),
    AUDIO_PENDING("Metin bekliyor (şarjda ya da vardiya bitince)", "Mətn gözləyir (şarjda və ya növbə bitəndə)"),
    AUDIO_NO_TEXT("Metin yok: telefon yazıya dökemedi", "Mətn yoxdur: telefon mətnə çevirə bilmədi"),
    OSET_APPS("İzlenen uygulamalar", "İzlənən tətbiqlər"),
    OSET_APPS_NONE("Seçili uygulama yok", "Seçilmiş tətbiq yoxdur"),
    OSET_APPS_PICK("Uygulamaları seç", "Tətbiqləri seç"),
    OSET_NET("Net kazanç ve günlük hedef", "Xalis qazanc və gündəlik hədəf"),
    OSET_NET_NOTE(
        "Net = brüt + bahşiş − filo komisyonu − enerji maliyeti. Enerji maliyeti = ölçülen Wh × kWh fiyatı ÷ şarj verimi. kWh fiyatı girilmezse ya da enerji ölçülmediyse maliyet hesaba katılmaz ve raporda yazılır.",
        "Xalis = ümumi + çaypulu − filo komissiyası − enerji xərci. Enerji xərci = ölçülən Wh × kWh qiyməti ÷ şarj səmərəsi. kWh qiyməti daxil edilməsə və ya enerji ölçülməsə xərc hesaba alınmır və hesabatda yazılır.",
    ),
    OSET_KWH("kWh fiyatı (₼)", "kWh qiyməti (₼)"),
    OSET_EFFICIENCY("Şarj verimi (yüzde)", "Şarj səmərəsi (faiz)"),
    OSET_GOAL("Günlük net hedef (₼)", "Gündəlik xalis hədəf (₼)"),
    OSET_REPORT_CHANNEL("Gün sonu raporu", "Gün sonu hesabatı"),
    OSET_UNSET("girilmedi", "daxil edilməyib"),
    OSET_DEFAULT("%s (varsayılan)", "%s (susmaya görə)"),
    OSET_EMPTY_CLEARS("Boş bırakıp kaydedersen değer silinir.", "Boş buraxıb yadda saxlasan dəyər silinir."),
    OSET_INVALID("Geçersiz değer: %s ile %s arasında bir sayı yaz.", "Yanlış dəyər: %s ilə %s arasında bir rəqəm yaz."),
}

val Tab.label: Text
    get() = when (this) {
        Tab.MAP -> Text.TAB_MAP
        Tab.ORDERS -> Text.TAB_ORDERS
        Tab.SCOOTER -> Text.TAB_SCOOTER
        Tab.REMOTE -> Text.TAB_REMOTE
        Tab.MORE -> Text.TAB_MORE
    }
