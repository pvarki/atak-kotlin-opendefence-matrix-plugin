package fi.opendefence.atak.matrix.core

import kotlin.test.Test
import kotlin.test.assertEquals

class DisplayNameTest {
    private val server = "imonkey87-261125-1.solution.example"

    @Test
    fun dropsTheOwnDeploymentFromAColleaguesName() =
        assertEquals("Alpha2imonkey", DisplayName.shown("Alpha2imonkey imonkey87-261125-1", "@alpha2imonkey:$server", server))

    @Test
    fun ignoresCase() = assertEquals("Hawk", DisplayName.shown("Hawk IMONKEY87-261125-1", "@hawk:$server", server))

    @Test
    fun keepsAnotherDeploymentsName() =
        assertEquals(
            "Hawk bravo-1",
            DisplayName.shown("Hawk bravo-1", "@hawk:bravo-1.solution.example", server),
        )

    @Test
    fun keepsANameFromAnotherServerEvenWithTheSameWord() =
        assertEquals(
            "Hawk imonkey87-261125-1",
            DisplayName.shown("Hawk imonkey87-261125-1", "@hawk:other.example", server),
        )

    @Test
    fun keepsANameThatIsOnlyTheDeployment() =
        assertEquals("imonkey87-261125-1", DisplayName.shown("imonkey87-261125-1", "@x:$server", server))

    @Test
    fun keepsTheDeploymentInsideAName() =
        assertEquals("Hawkimonkey87-261125-1", DisplayName.shown("Hawkimonkey87-261125-1", "@hawk:$server", server))

    @Test
    fun keepsTheNameWithoutAServer() {
        assertEquals("Hawk imonkey87-261125-1", DisplayName.shown("Hawk imonkey87-261125-1", "@hawk:$server", null))
        assertEquals("Hawk imonkey87-261125-1", DisplayName.shown("Hawk imonkey87-261125-1", "@hawk:$server", ""))
    }

    @Test
    fun directRoomNamesDropTheOwnDeployment() {
        assertEquals("Hawk", DisplayName.withoutDeployment("Hawk imonkey87-261125-1", server))
        assertEquals("Hawk", DisplayName.withoutDeployment("  Hawk   imonkey87-261125-1 ", server))
        assertEquals("Hawk bravo-1", DisplayName.withoutDeployment("Hawk bravo-1", server))
        assertEquals("Hawk imonkey87-261125-1", DisplayName.withoutDeployment("Hawk imonkey87-261125-1", null))
    }
}
