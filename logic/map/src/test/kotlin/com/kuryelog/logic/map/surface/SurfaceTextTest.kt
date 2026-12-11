package com.kuryelog.logic.map.surface

import com.kuryelog.logic.core.Lang
import org.junit.Assert.*
import org.junit.Test

/** Yüzey ekranı metinleri (YolGo `surface_screen.dart` etiketleri; Y14 `RoadScoreDisplay` testleri S48-6'da kalibrasyonla birlikte söküldü; ekran testleri `:app`'te). */
class SurfaceTextTest {
    @Test fun measurementAndSurfaceLabelsInBothLanguages() {
        assertEquals("Yol ölçülüyor", SurfaceText.measurementLabel(MeasurementState.RIDING, Lang.TR))
        assertEquals("Yol ölçülür", SurfaceText.measurementLabel(MeasurementState.RIDING, Lang.AZ))
        assertEquals(6, MeasurementState.entries.map { SurfaceText.measurementLabel(it, Lang.TR) }.distinct().size)
        assertEquals(10, SurfaceLabel.entries.map { SurfaceText.surfaceLabel(it, Lang.AZ) }.distinct().size)
        assertEquals("Kapalı · rota kullanmasın", SurfaceText.passability(Passability.CLOSED, Lang.TR))
    }

    @Test fun pieceTitlesDirectionAndSubtitles() {
        val s = SurfaceSummary("1/a/0/1", 1, 0, 1, "p", 50.0, .9, 50.0, 0.0, 3, 0, 1.0, 4.0, 2, 0.0, 40.0, 49.0)
        assertEquals("Nizami · → 2", SurfaceText.pieceTitle("Nizami", s))
        assertEquals("Nizami · ← 2", SurfaceText.pieceTitle("Nizami", SurfaceSummary("1/a/1/1", 1, 1, 1, "p", 50.0, .9, 50.0, 0.0, 3, 0, 1.0, 4.0, 2, 0.0, 40.0, 49.0)))
        assertEquals("güven 90% · 3 geçiş · 2 darbe", SurfaceText.pieceSubtitle(s, Lang.TR))
        assertEquals("4 parça · 1.2 km", SurfaceText.streetSubtitle(4, 1200.0, Lang.TR)); assertEquals("3 hissə · 150 m", SurfaceText.streetSubtitle(3, 150.0, Lang.AZ))
    }

    // A10.4b: `:app` ekranlarındaki birleşik metinler buraya taşındı (TextCoverageTest: `:app`'te yerel harfli düz metin olmaz).
    @Test fun detailLinesInBothLanguages() {
        val s = SurfaceSummary("1/a/0/1", 1, 0, 1, "p", 50.0, .9, 50.0, 0.0, 3, 0, 1.0, 4.0, 2, 0.0, 40.0, 49.0)
        assertEquals(listOf("Rota/harita puanı: 50/100", "güven 90%", "3 bağımsız geçiş · 50 m ölçüldü", "Bozuk ölçülen mesafe: 0%", "2 tarafsız darbe olayı · 4.0 /100 m",
            "Geçilebilirlik: yüzeyden çıkarılmaz; elle kapanış ayrı kaydedilir", "Son ölçüm: 1970-01-01 04:00"), SurfaceText.detailLines(s, Lang.TR))
        val short = SurfaceSummary("1/a/0/1", 1, 0, 1, "p", 50.0, .9, 10.0, 5.0, 3, 0, 1.0, 4.0, 2, 0.0, 40.0, 49.0)
        assertEquals(listOf("Marşrut/xəritə balı: 50/100", "inam 90%", "3 müstəqil keçid · 10 m ölçüldü", "Nahamar ölçülən məsafə: 50%", "2 neytral zərbə hadisəsi · — /100 m",
            "Keçid: səthdən çıxarılmır; bağlanma ayrı qeyd olunur", "Son ölçmə: 1970-01-01 04:00"), SurfaceText.detailLines(short, Lang.AZ))
    }

    @Test fun impactEventLines() {
        assertEquals("Darbe · 7.46 m/s²", SurfaceText.impactTitle(7.456, Lang.TR))
        assertEquals("Zərbə · 7.46 m/s²", SurfaceText.impactTitle(7.456, Lang.AZ))
        assertEquals("1970-01-01 04:00:00\nOtomatik · tür bilinmiyor · GPS 3.0 m", SurfaceText.impactSubtitle(0, 3.0, Lang.TR))
        assertEquals("1970-01-01 04:00:00\nAvtomatik · növ bilinmir · GPS 3.0 m", SurfaceText.impactSubtitle(0, 3.0, Lang.AZ))
    }

    @Test fun technicalAndDiagnosticsBlocks() {
        val s = SurfaceSummary("k", 1, 0, 0, "p", 50.0, .9, 50.0, 0.0, 1, 0, 0.5, 4.0, 2, 7.0, 40.0, 49.0, p95 = 3.0, jerk = 1.234, bands = listOf(.1, .25))
        assertEquals("RMS 0.500 m/s² · jerk 1.23 m/s³\nDarbe max 7.00 · P95 3.00 m/s²\nGyro — rad/s\nGPS 4.0 m · 50 m segment · 100% ölçüm kapsamı\nBantlar 0.100 / 0.250",
            SurfaceText.technical(s))
        assertEquals("Durum: closed\nNeden: day_closed\nBoot ms: 0\nGüven: 0.0\nBekleyen: 0 · kabul: 0\nAlgoritma v2 · 50 m · 8.0 s tampon\nHP 0.7 Hz · LP 35.0 Hz · darbe 6.0 m/s²",
            SurfaceText.diagnostics(SurfaceView(), SurfaceProfile()))
    }

    @Test fun bandStatusShowsPassesOnlyWhenValidated() {
        assertEquals("3 / 4 geçiş · kalibre", SurfaceText.bandStatus(CalibrationBand(.2, .9, 3, 4, 0), Lang.TR))
        assertEquals("3 / 4 keçid · kalibrə olunub", SurfaceText.bandStatus(CalibrationBand(.2, .9, 3, 4, 0), Lang.AZ))
        assertEquals("Kalibrasyon bekliyor", SurfaceText.bandStatus(null, Lang.TR))
        assertEquals("Kalibrasiya gözlənilir", SurfaceText.bandStatus(CalibrationBand(.2, .9, 2, 4, 0), Lang.AZ))
    }

    @Test fun uiTextHasBothLanguagesAndIsTranslated() {
        for (t in SurfaceUiText.entries) { assertTrue(t.name, t.tr.isNotBlank()); assertTrue(t.name, t.az.isNotBlank()) }
        assertEquals(setOf("NEW_PROFILE_HINT"), SurfaceUiText.entries.filter { it.tr == it.az }.map { it.name }.toSet())
    }

    // ---- S48-6 ----

    @Test fun scaleLineShowsEndsWhenValidOtherwiseProgress() {
        val stats = QualityStats(finalM = 1200.0, bestName = "Nizami", best = .2, worstName = "", worst = .8)
        assertEquals("En iyi: Nizami · En kötü: isimsiz yol · 1.2 km kesinleşti",
            SurfaceText.scaleLine(stats, QualityScale.Ends(.2, .8, 1200.0), "isimsiz yol", Lang.TR))
        assertEquals("Ölçek oluşuyor: 640 / 1000 m", SurfaceText.scaleLine(QualityStats(finalM = 640.0), null, "-", Lang.TR))
        assertEquals("Şkala formalaşır: 1200 / 1000 m", SurfaceText.scaleLine(stats, QualityScale.Ends(1.0, 1.2, 1200.0), "-", Lang.AZ))
    }

    @Test fun sectionLines() {
        assertEquals("15–40 m · ← · 7,3", SurfaceText.sectionTitle(15.0, 40.0, 1, 7.25))
        assertEquals("0–5 m · → · —", SurfaceText.sectionTitle(0.0, 5.0, 0, null))
        assertEquals("RMS 0.420 m/s² · 18 km/sa · darbe 3.5 m/s² · komşudan 2", SurfaceText.sectionSubtitle(.42, 18.2, 3.5, 2, Lang.TR))
        assertTrue(SurfaceText.qualityCounts(QualityStats(500.0, 30.0, 1), Lang.TR).contains("ölçülemeyen şerit: 1"))
    }
}
