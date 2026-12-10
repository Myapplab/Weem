package com.kuryelog.logic.map.ui

import com.kuryelog.logic.core.Bilingual

/**
 * Harita ekranlarının iki dilli metinleri (MAP.md 6; `:app` kaynağında düz metin olmaz, `logic/app` `TextCoverageTest`). YolGo metinleri harfiyen; WEEM'e özgü olanlar
 * (vardiya kartı ve ev uyarısı, M-12-2, 7.17) MAP.md'deki önerilerle.
 */
enum class MapText(override val tr: String, override val az: String) : Bilingual {
    BASE_INFO("Rota ve sokak kararlarını her altlıkta WEEM hesaplar; Google Maps yalnız görüntüdür.", "Marşrutu və küçə qaydalarını hər altlıqda WEEM hesablayır; Google Maps yalnız görüntüdür."),
    BASE_TITLE("Harita görünümü", "Xəritənin görünüşü"),
    /** S37: anahtarsız derlemede Google Maps satırı pasif; neden ve çözüm (anahtar APK'ya derlemede girer, uygulamadan girilemez). */
    BASE_GOOGLE_NO_KEY(
        "Bu APK Maps anahtarı olmadan derlendi. Google Maps için anahtar GitHub'da GOOGLE_MAPS_API_KEY gizli değişkenine girilip APK yeniden derlenmeli; uygulamadaki Places anahtarı haritayı açmaz.",
        "Bu APK Maps açarı olmadan yığılıb. Google Maps üçün açar GitHub-da GOOGLE_MAPS_API_KEY gizli dəyişəninə yazılıb APK yenidən yığılmalıdır; tətbiqdəki Places açarı xəritəni açmır.",
    ),
    CANCEL("Vazgeç", "Ləğv et"),
    COMPLETED_ORDERS("Tamamlanan sipariş", "Tamamlanan sifariş"),
    TIPS_TODAY("Bahşiş bugün", "Bu gün bəxşiş"),
    DATA_DOWNLOAD("İndir / güncelle", "Yüklə / yenilə"),
    DATA_EDGES("yol parçası", "yol hissəsi"),
    DATA_ELEVATION("Yükseklik: ", "Hündürlük: "),
    DATA_ELEVATION_LO("yükseklik ", "hündürlük "),
    DATA_INFO("OSM yolları ayda bir güncellemek yeterli. Geniş bölge daha büyük indirme demek.", "Xəritə tətbiqin içində gəlir; burdan yalnız yeniləmək olar. Böyük Bakı daha çox yer tutur."),
    DATA_NOT_READY("Hazır değil", "Hazır deyil"),
    DATA_TITLE("Harita verisi", "Xəritə məlumatları"),
    DATA_UPDATED("Güncelleme: ", "Yenilənib: "),
    DAY_OFF("Gün kapalı · evden çıkınca otomatik başlar", "Gün bağlıdır · evdən çıxanda avtomatik başlayır"),
    EARNINGS_LAYER("Kazanç haritası", "Qazanc xəritəsi"),
    EARNINGS_LAYER_SUB(
        "Geçmiş siparişlerden saat dilimine göre ₼/saat. 2 telefonda Receiver'da veri yoksa katman boş kalır.",
        "Keçmiş sifarişlərdən saat aralığına görə ₼/saat. 2 telefonda Receiver-də məlumat yoxdursa qat boş qalır.",
    ),
    END("Günü bitir", "Günü tamamla"),
    /** S47 B2a (K1): ikinci batarya kapasitesi ayarı. */
    EXT_PACK_WH("İkinci batarya kapasitesi (Wh)", "İkinci batareyanın tutumu (Vt·saat)"),
    EXT_PACK_INFO(
        "Kalan enerji ve menzil iç batarya + ikinci batarya yüzdesi × bu değerle hesaplanır. 0 = ikinci batarya yok say. Varsayılan 468 Wh (doğrulanmadı).",
        "Qalan enerji və məsafə daxili batareya + ikinci batareyanın faizi × bu dəyərlə hesablanır. 0 = ikinci batareya nəzərə alınmır. Standart 468 Vt·saat (yoxlanılmayıb).",
    ),
    EXT_PACK_INVALID("0 ile 3000 arasında bir sayı yaz.", "0 ilə 3000 arasında rəqəm yaz."),
    /** S48-16: harici batarya bitince eve dön uyarısı ayarı. */
    GO_HOME_EXT("Harici batarya bitince eve dön uyarısı", "Xarici batareya bitəndə evə qayıt xəbərdarlığı"),
    GO_HOME_EXT_SUB(
        "Harici batarya bitip ana batarya %50'ye inince sorar; sipariş varsa teslimden sonra",
        "Xarici batareya bitib əsas batareya 50%-ə düşəndə soruşur; sifariş varsa təhvildən sonra",
    ),
    END_ASK("Günü bitir?", "Günü tamamlamaq istəyirsən?"),
    END_CONFIRM("Bitir", "Tamamla"),
    END_TEXT("Kayıt durur ve günün istatistiği açılır.", "Günün qeydi tamamlanır və statistika açılır."),
    LIGHT_WAITING("Trafik ışığında bekliyorsun", "İşıqforda gözləyirsən"),
    HOME("Eve dön", "Evə qayıt"),
    HOME_ASK("Evine rota çizilsin mi? Aktif gün devam eder.", "Evə marşrut çəkilsin? Aktiv gün davam edir."),
    HOME_MISSING("Ev konumu ayarlanmamış — Daha fazla → Ev konumu", "Ev məkanı təyin edilməyib — Daha çox → Ev məkanı"),
    HOUR("sa", "saat"),
    LOCATE_FREE("Konumuma dön", "Mövqeyimə qayıt"),
    LOCATE_HEADING("Gidiş yönüne çevir", "Hərəkət istiqamətinə çevir"),
    LOCATE_NORTH("Kuzey yukarı", "Şimal yuxarı"),
    MAPS_HELP("Google Cloud’da bu anahtarın projesinde Maps SDK for Android ve faturalandırma açık olmalı. Anahtar kısıtlaması Android uygulamaları olmalı; paket ve SHA-1 aşağıdaki değerlerle eşleşmeli.", "Google Cloud-da bu açarın layihəsində Maps SDK for Android və ödəniş hesabı aktiv olmalıdır. Açar Android tətbiqləri üçün olmalı, paket və SHA-1 aşağıdakı məlumatlarla uyğun gəlməlidir."),
    MAPS_KEY_APK("APK harita anahtarı", "APK xəritə açarı"),
    MAPS_KEY_NONE("Anahtar eklenmemiş", "Açar əlavə edilməyib"),
    MAPS_KEY_OPEN("Anahtar ayarlarını aç", "Açar parametrlərini aç"),
    MAPS_SDK_OPEN("Maps SDK ayarlarını aç", "Maps SDK parametrlərini aç"),
    MAPS_SHA_COPY("SHA-1 kopyala", "SHA-1-i kopyala"),
    MIN("dk", "dəq"),
    NO("yok", "yoxdur"),
    NO_ORDER("Sipariş yok · Wolt/Bolt'ta sipariş başlayınca burada görünür", "Sifariş yoxdur · Wolt/Bolt-da sifariş başlayanda burada görünəcək"),
    PHASE_AT_CUSTOMER("Müşteriye vardın", "Müştəriyə çatdın"),
    PHASE_AT_RESTAURANT("Restorana vardın", "Restorana çatdın"),
    PHASE_NONE("Sipariş", "Sifariş"),
    PHASE_READY("Sipariş alındı", "Sifariş götürüldü"),
    PHASE_TO_CUSTOMER("Müşteriye gidiyorsun", "Müştəriyə gedirsən"),
    PHASE_TO_RESTAURANT("Restorana gidiyorsun", "Restorana gedirsən"),
    PLAY_OK("Hazır", "Hazırdır"),
    PLAY_UNKNOWN("Kontrol edilemedi", "Yoxlama tamamlanmadı"),
    PLAY_UPDATE("Güncelleme veya etkinleştirme gerekiyor (kod %d)", "Yeniləmək və ya aktivləşdirmək lazımdır (kod %d)"),
    QUEUED_PICKED("Alındı", "Götürüldü"),
    QUEUED_WAITING("Alış bekliyor", "Götürülmə gözləyir"),
    REGION_CENTRAL("Merkez Bakü", "Mərkəzi Bakı"),
    REGION_WIDE("Geniş Bakü", "Böyük Bakı"),
    ROUTE("Rota", "Marşrut"),
    SEARCH_HINT("Adres veya mekân ara", "Ünvan və ya obyekt axtar"),
    SEC("sn", "san"),
    SETTINGS_TITLE("Harita ayarları", "Xəritə tənzimləmələri"),
    SETUP_ATTRIBUTION("Harita © OpenStreetMap katkıcıları · Yükseklik: SRTM", "Xəritə © OpenStreetMap iştirakçıları · Hündürlük: SRTM"),
    SETUP_DOWNLOAD("İndir ve başla", "Yüklə və başla"),
    SETUP_KEEP_ON("Ekranı açık tut. Uygulamayı kapatma.", "Ekranı açıq saxla. Tətbiqi bağlama."),
    SETUP_PREPARING("Bakü haritası hazırlanıyor…", "Bakı xəritəsi hazırlanır…"),
    SETUP_TEXT("Rota, yokuş ve batarya tahmini için Bakü yolları bir kez indirilir.", "Marşrut, yoxuş və batareya hesabı üçün Bakı yolları bir dəfə yüklənir."),
    SETUP_TITLE("Bakü yol haritası", "Bakı yol xəritəsi"),
    SHOW_PANELS("Panelleri göster", "Panelləri göstər"),
    STATS("İstatistik", "Statistika"),
    YES("var", "var");
}
