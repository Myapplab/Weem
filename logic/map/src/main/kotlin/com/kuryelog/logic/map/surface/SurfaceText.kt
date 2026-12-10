package com.kuryelog.logic.map.surface

import com.kuryelog.logic.core.Lang
import com.kuryelog.logic.map.calibration.RoadCalibrationReferences
import com.kuryelog.logic.map.calibration.RoadReferenceConflict
import com.kuryelog.logic.map.input.tl
import java.util.Locale

/** Yol puanı satırlarının modeli: [lines] sırayla gösterilir; [prompt] doluysa dokununca [promptBand] bandında kalibrasyon açılır. */
class RoadScoreView(val lines: List<String>, val prompt: String?, val promptBand: Int?)

/**
 * Yüzey ve kalibrasyon ekranlarının metinleri (YolGo `surface_screen.dart` etiketleri, `road_score.dart` `RoadScoreDisplay`, TR/AZ). Çizim `:app`'te;
 * metin ve sıra burada (Android'siz test edilir).
 */
object SurfaceText {
    fun measurementLabel(state: MeasurementState, lang: Lang): String = when (state) {
        MeasurementState.CLOSED -> tl(lang, "Sipariş etabı dışında", "Sifariş mərhələsindən kənar")
        MeasurementState.RIDING -> tl(lang, "Yol ölçülüyor", "Yol ölçülür")
        MeasurementState.STOPPED -> tl(lang, "Durdu · ölçüm bekliyor", "Dayandı · ölçmə gözləyir")
        MeasurementState.WALKING -> tl(lang, "Yürüyüş · ölçüm durdu", "Piyada · ölçmə dayandı")
        MeasurementState.UNCERTAIN -> tl(lang, "Hareket doğrulanıyor", "Hərəkət yoxlanılır")
        MeasurementState.MANUAL_PAUSED -> tl(lang, "Ölçüm elle duraklatıldı", "Ölçmə əl ilə dayandırıldı")
    }

    fun surfaceLabel(label: SurfaceLabel, lang: Lang): String = when (label) {
        SurfaceLabel.UNKNOWN -> tl(lang, "Türü bilinmiyor", "Növü bilinmir")
        SurfaceLabel.SMOOTH -> tl(lang, "Düzgün yüzey", "Hamar səth")
        SurfaceLabel.ROUGH -> tl(lang, "Bozuk yüzey", "Nahamar səth")
        SurfaceLabel.POTHOLE -> tl(lang, "Çukur", "Çuxur")
        SurfaceLabel.PATCH -> tl(lang, "Yama", "Yamaq")
        SurfaceLabel.RAISED_ASPHALT -> tl(lang, "Kabarmış asfalt", "Qabarıq asfalt")
        SurfaceLabel.DIRT -> tl(lang, "Toprak", "Torpaq")
        SurfaceLabel.GRAVEL -> tl(lang, "Çakıl", "Çınqıl")
        SurfaceLabel.HUMP -> tl(lang, "Kasis", "Sürət maneəsi")
        SurfaceLabel.OBSTACLE -> tl(lang, "Engel", "Maneə")
    }

    fun passability(access: Passability, lang: Lang): String = when (access) {
        Passability.UNKNOWN -> tl(lang, "Geçiş bilinmiyor", "Keçid bilinmir")
        Passability.PASSABLE -> tl(lang, "Geçilebilir", "Keçmək olar")
        Passability.CLOSED -> tl(lang, "Kapalı · rota kullanmasın", "Bağlı · marşrut istifadə etməsin")
    }

    /** Hız aralıkları (profil bandı 0–3) ve doğrulama durumu. */
    val SPEED_BINS = listOf("2.5–8 km/h", "8–15 km/h", "15–22 km/h", "22+ km/h")

    fun qualityIntro(lang: Lang) = tl(
        lang,
        "Sokak puanı, sokağın 50 m parçalarının uzunluk ağırlıklı ortancasıdır (1–10, aynı hız bandındaki kalibrasyon referanslarından). " +
            "Puanlı ölçüm 3 parçadan ya da 200 m'den azsa \"ölçüm az\" yazar. Sokağa dokun: 50 m parçalar. Bu puan IRI değildir.",
        "Küçə balı küçənin 50 m hissələrinin uzunluğa görə çəkili medianıdır (1–10, eyni sürət aralığındakı kalibrasiya referanslarından). " +
            "Balı olan ölçmə 3 hissədən və ya 200 m-dən azdırsa \"ölçmə az\" yazılır. Küçəyə toxun: 50 m hissələr. Bu bal IRI deyil.",
    )

    fun km(m: Double): String = if (m < 1000) "${Math.round(m)} m" else "${String.format(Locale.US, "%.1f", m / 1000)} km"

    fun streetSubtitle(pieces: Int, meters: Double, lang: Lang) = "$pieces ${tl(lang, "parça", "hissə")} · ${km(meters)}"

    fun pieceSubtitle(s: SurfaceSummary, lang: Lang) =
        "${tl(lang, "güven", "inam")} ${Math.round(s.confidence * 100)}% · ${s.passes} ${tl(lang, "geçiş", "keçid")} · ${s.impacts} ${tl(lang, "darbe", "zərbə")}"

    fun pieceTitle(roadName: String, s: SurfaceSummary) = "$roadName · ${if (s.direction == 0) "→" else "←"} ${s.segmentIndex + 1}"

    /**
     * Bir ölçümün yol puanı satırları (`RoadScoreDisplay`): puan ya da "Referans bekliyor"; çelişen referanslar; doğrulanmış darbe uyarısı; farklı hız
     * bandı; referans dışı hız; eksik seviyeler (dokununca [RoadScoreView.promptBand] bandında kalibrasyon); hız bilinmiyorsa uyarı.
     */
    fun roadScore(
        references: RoadCalibrationReferences, rms: Double?, speedKmh: Double?, lang: Lang, excludingId: String? = null,
        showMissingLevels: Boolean = true, confirmedShock: Boolean = false,
    ): RoadScoreView {
        val referenceBand = references.roadReferenceBand(speedKmh, excludingId)
        val score = if (rms == null) null else references.score(rms, speedKmh, excludingId)
        val band = RoadCalibrationReferences.speedBand(speedKmh)
        // Outside the supported range, the action opens exactly the displayed fallback.
        val promptBand = band ?: referenceBand
        val conflicts = if (referenceBand == null) emptyList() else references.conflicts(referenceBand, excludingId)
        val label = when {
            score == null -> tl(lang, "Referans bekliyor", "Referans gözlənilir")
            score.value != null -> "${score.label}/10"
            score.betterThan != null -> tl(lang, score.label, "${score.betterThan} səviyyəsindən yaxşı")
            else -> tl(lang, score.label, "${score.worseThan} səviyyəsindən pis")
        }
        val shock = tl(lang, "⚠ Doğrulanmış darbe", "⚠ Təsdiqlənmiş zərbə")
        val lines = ArrayList<String>()
        if (conflicts.isEmpty()) lines += "${tl(lang, "Yol puanı", "Yol balı")}: $label${if (confirmedShock) " · $shock" else ""}"
        for (c in conflicts) lines += conflictLine(c, lang)
        if (conflicts.isNotEmpty() && confirmedShock) lines += shock
        if (referenceBand != null && referenceBand != band) {
            lines += tl(lang, "Farklı hız bandı · en yakın $referenceBand km/h referansı kullanıldı", "Fərqli sürət aralığı · ən yaxın $referenceBand km/h referansı istifadə edildi")
        }
        if (speedKmh != null && band == null) lines += tl(lang, "Hız referans bantları dışında (12,5–32,5 km/h)", "Sürət referans aralıqlarından kənardadır (12,5–32,5 km/h)")
        var prompt: String? = null
        if (showMissingLevels && promptBand != null) prompt = missingLevelsPrompt(references, promptBand, lang)
        if (speedKmh == null) lines += tl(lang, "Ölçüm hızı bilinmiyor; hız bandı seçilemedi.", "Ölçmə sürəti bilinmir; sürət aralığı seçilmədi.")
        return RoadScoreView(lines, prompt, if (prompt != null) promptBand else null)
    }

    /** Çelişen iki seviye (eşit ya da ters sıralı medyan): "6 ve 7 ters sırada — birini tekrar kalibre et (RMS …)". */
    fun conflictLine(c: RoadReferenceConflict, lang: Lang): String {
        val rel = if (c.lowerRms == c.upperRms) tl(lang, "eşit", "bərabərdir") else tl(lang, "ters sırada", "tərs sıradadır")
        val rmsText = "RMS ${c.lower}: ${String.format(Locale.US, "%.3f", c.lowerRms)}, ${c.upper}: ${String.format(Locale.US, "%.3f", c.upperRms)} m/s²"
        return tl(lang, "${c.lower} ve ${c.upper} $rel — birini tekrar kalibre et ($rmsText)", "${c.lower} və ${c.upper} $rel — birini yenidən kalibrasiya et ($rmsText)")
    }

    /** "Şu seviyeleri kalibre et: 1, 2 · 20 ±2,5 km/h"; eksik seviye yoksa null. */
    fun missingLevelsPrompt(references: RoadCalibrationReferences, band: Int, lang: Lang): String? {
        val levels = references.missingLevels(band)
        if (levels.isEmpty()) return null
        return "${tl(lang, "Şu seviyeleri kalibre et", "Bu səviyyələri kalibrasiya et")}: ${levels.joinToString(", ")} · $band ±2,5 km/h"
    }

    // ---- S48-6 göreli ölçek ve kısımlar ----

    /** Ölçek satırı: geçerliyse uç sokaklar ve kesinleşen uzunluk, değilse "Ölçek oluşuyor: <m> / 1000 m". */
    fun scaleLine(stats: QualityStats, ends: QualityScale.Ends?, unnamed: String, lang: Lang): String {
        if (ends?.valid != true) return "${tl(lang, "Ölçek oluşuyor", "Şkala formalaşır")}: ${Math.round(stats.finalM)} / ${QualityScale.VALID_M.toInt()} m"
        val best = stats.bestName?.takeIf { it.isNotEmpty() } ?: unnamed
        val worst = stats.worstName?.takeIf { it.isNotEmpty() } ?: unnamed
        return "${tl(lang, "En iyi", "Ən yaxşı")}: $best · ${tl(lang, "En kötü", "Ən pis")}: $worst · ${km(stats.finalM)} ${tl(lang, "kesinleşti", "dəqiqləşdi")}"
    }

    /** Kısım satırı: "<baş>–<son> m · <yön> · <1–10>" (geçersiz ölçekte "—"). */
    fun sectionTitle(fromM: Double, toM: Double, direction: Int, score10: Double?) =
        "${Math.round(fromM)}–${Math.round(toM)} m · ${if (direction == 0) "→" else "←"} · ${score10?.let { String.format(Locale.US, "%.1f", it).replace('.', ',') } ?: "—"}"

    /** Kısım alt yazısı: ham RMS, hız, darbe; komşudan doldurulan hücre varsa not. */
    fun sectionSubtitle(rms: Double, kmh: Double, peak: Double, filled: Int, lang: Lang) =
        "RMS ${f(3, rms)} m/s² · ${Math.round(kmh)} ${tl(lang, "km/sa", "km/saat")} · ${tl(lang, "darbe", "zərbə")} ${f(1, peak)} m/s²" +
            if (filled > 0) " · ${tl(lang, "komşudan", "qonşudan")} $filled" else ""

    /** Ölçüm ekranındaki sayılar: kesinleşen ve bekleyen uzunluk, ölçülemeyen şerit. */
    fun qualityCounts(stats: QualityStats, lang: Lang) =
        "${tl(lang, "Kesinleşen", "Dəqiqləşən")}: ${km(stats.finalM)} · ${tl(lang, "bekleyen", "gözləyən")}: ${km(stats.pendingM)} · " +
            "${tl(lang, "ölçülemeyen şerit", "ölçülə bilməyən zolaq")}: ${stats.unmeasurable}"

    private fun f(digits: Int, v: Double?) = v?.let { String.format(Locale.US, "%.${digits}f", it) } ?: "—"

    /** Parça ayrıntısı: rota/harita puanı, güven, geçiş ve mesafe, bozuk oran, darbe yoğunluğu, geçilebilirlik notu, son ölçüm. */
    fun detailLines(s: SurfaceSummary, lang: Lang): List<String> = listOf(
        "${tl(lang, "Rota/harita puanı", "Marşrut/xəritə balı")}: ${Math.round(s.score)}/100",
        "${tl(lang, "güven", "inam")} ${Math.round(s.confidence * 100)}%",
        "${s.passes} ${tl(lang, "bağımsız geçiş", "müstəqil keçid")} · ${km(s.meters)} ${tl(lang, "ölçüldü", "ölçüldü")}",
        "${tl(lang, "Bozuk ölçülen mesafe", "Nahamar ölçülən məsafə")}: ${Math.round(s.roughFraction * 100)}%",
        "${s.impacts} ${tl(lang, "tarafsız darbe olayı", "neytral zərbə hadisəsi")} · ${f(1, s.impactsPer100M)} /100 m",
        "${tl(lang, "Geçilebilirlik", "Keçid")}: ${tl(lang, "yüzeyden çıkarılmaz; elle kapanış ayrı kaydedilir", "səthdən çıxarılmır; bağlanma ayrı qeyd olunur")}",
        "${tl(lang, "Son ölçüm", "Son ölçmə")}: ${BakuTime.stamp(s.lastAt, seconds = false)}",
    )

    /** Darbe olayı satırı: başlık (tepe ivme) ve alt yazı (Bakü saati, otomatik, GPS doğruluğu). */
    fun impactTitle(peak: Double, lang: Lang) = "${tl(lang, "Darbe", "Zərbə")} · ${f(2, peak)} m/s²"

    fun impactSubtitle(utc: Long, accuracy: Double, lang: Lang) =
        "${BakuTime.stamp(utc)}\n${tl(lang, "Otomatik · tür bilinmiyor · GPS", "Avtomatik · növ bilinmir · GPS")} ${f(1, accuracy)} m"

    /** "Teknik ölçümler" bloğu (YolGo'da yalnız Türkçe). */
    fun technical(s: SurfaceSummary) =
        "RMS ${f(3, s.rms)} m/s² · jerk ${f(2, s.jerk)} m/s³\n" +
            "Darbe max ${f(2, s.hardest)} · P95 ${f(2, s.p95)} m/s²\n" +
            "Gyro ${f(3, s.gyro)} rad/s\nGPS ${f(1, s.accuracy)} m · ${Math.round(s.segmentLength)} m segment · ${Math.round(s.coverage * 100)}% ölçüm kapsamı\n" +
            "Bantlar ${s.bands.joinToString(" / ") { f(3, it) }}"

    /** Hız aralığının kalibrasyon durumu: "3 / 4 geçiş · kalibre" ya da "Kalibrasyon bekliyor". */
    fun bandStatus(b: CalibrationBand?, lang: Lang) =
        if (b?.validated == true) "${b.smoothPasses} / ${b.roughPasses} ${tl(lang, "geçiş · kalibre", "keçid · kalibrə olunub")}" else SurfaceUiText.CALIBRATION_WAITING.get(lang)

    /** "Ölçüm tanılama" bloğu (YolGo'da yalnız Türkçe): kapı kararı, tampon sayaçları, algoritma ayarları. */
    fun diagnostics(view: SurfaceView, profile: SurfaceProfile) =
        "Durum: ${view.decision.state.name.lowercase()}\nNeden: ${view.decision.reason}\nBoot ms: ${view.decision.at}\nGüven: ${view.decision.confidence}\n" +
            "Bekleyen: ${view.pending} · kabul: ${view.accepted}\n" +
            "Algoritma v2 · ${profile.segmentM.toInt()} m · ${profile.bufferMs / 1000.0} s tampon\nHP ${profile.highPassHz} Hz · LP ${profile.lowPassHz} Hz · darbe ${profile.impactThreshold} m/s²"
}
