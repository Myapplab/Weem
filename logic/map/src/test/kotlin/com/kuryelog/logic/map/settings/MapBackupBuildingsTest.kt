package com.kuryelog.logic.map.settings

import com.kuryelog.logic.map.buildings.BuildingAccessBook
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** S48-12: bina erişimi defteri (`files/map/buildings.v1.json`) haftalık şifreli yedeğe girer ve geri yüklenebilir. */
class MapBackupBuildingsTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun buildingsFileIsBackedUpAndAccepted() {
        val dir = File(temp.newFolder("a"), "map").apply { mkdirs() }
        File(dir, BuildingAccessBook.FILE).writeText("""{"v":1,"buildings":[]}""")
        assertTrue("map/${BuildingAccessBook.FILE}" in MapBackup.files(dir, emptyList()).map { it.first })
        assertTrue(MapBackup.accepts("map/${BuildingAccessBook.FILE}"))
    }
}
