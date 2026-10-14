package com.cappielloantonio.tempo.util

import android.os.Bundle
import androidx.navigation.NavAction
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavDestination
import androidx.navigation.NavGraph
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.nullable
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

class NavigationUtilTest {
    private val albumPage = 10
    private val artistPage = 20
    private val toArtist = 30 // an action of the album page, to the artist page
    private val sheet = 40

    private val navController = mock(NavController::class.java)
    private val graph = mock(NavGraph::class.java)
    private val current = mock(NavDestination::class.java)
    private val entry = mock(NavBackStackEntry::class.java)

    @Before
    fun setUp() {
        `when`(navController.graph).thenReturn(graph)
        `when`(navController.currentDestination).thenReturn(current)
        `when`(navController.currentBackStackEntry).thenReturn(entry)
        for (destination in listOf(albumPage, artistPage, sheet)) {
            `when`(graph.findNode(destination)).thenReturn(mock(NavDestination::class.java))
        }
        showing(albumPage, null)
    }

    private fun showing(destination: Int, args: Bundle?) {
        `when`(current.id).thenReturn(destination)
        `when`(entry.arguments).thenReturn(args)
        `when`(current.getAction(toArtist)).thenReturn(if (destination == albumPage) NavAction(artistPage) else null)
    }

    private fun bundleOf(vararg pairs: Pair<String, Any>): Bundle {
        val bundle = mock(Bundle::class.java)
        `when`(bundle.isEmpty).thenReturn(pairs.isEmpty())
        `when`(bundle.keySet()).thenReturn(pairs.map { it.first }.toSet())
        for ((key, value) in pairs) {
            `when`(bundle.containsKey(key)).thenReturn(true)
            @Suppress("DEPRECATION")
            `when`(bundle.get(key)).thenReturn(value)
        }
        return bundle
    }

    @Test
    fun navigatesToADestination() {
        val args = bundleOf("album" to Any())

        NavigationUtil.navigate(navController, sheet, args)

        verify(navController).navigate(sheet, args)
    }

    @Test
    fun anActionOfThePageShownIsTaken() {
        NavigationUtil.navigate(navController, toArtist, null)

        verify(navController).navigate(toArtist, null)
    }

    @Test
    fun anActionOfAPageAlreadyLeftIsSkipped() {
        // The first tap already opened the artist page; the second tap's action belongs to the album page
        showing(artistPage, bundleOf("artist" to Any()))

        NavigationUtil.navigate(navController, toArtist, bundleOf("artist" to Any()))

        verify(navController, never()).navigate(anyInt(), nullable(Bundle::class.java))
    }

    @Test
    fun theSamePageForTheSameItemIsNotOpenedTwice() {
        val album = Any()
        showing(albumPage, bundleOf("album" to album))

        NavigationUtil.navigate(navController, albumPage, bundleOf("album" to album))

        verify(navController, never()).navigate(anyInt(), nullable(Bundle::class.java))
    }

    @Test
    fun theSamePageForAnotherItemIsOpened() {
        // A similar artist from an artist page
        showing(artistPage, bundleOf("artist" to Any()))
        val other = bundleOf("artist" to Any())

        NavigationUtil.navigate(navController, artistPage, other)

        verify(navController).navigate(artistPage, other)
    }

    @Test
    fun aTapOnAPageAlreadyCoveredIsSkipped() {
        // Two album tiles tapped together on Home: the first opened album A over Home
        `when`(entry.id).thenReturn("albumA")
        showing(albumPage, bundleOf("album" to Any()))

        NavigationUtil.navigate(navController, "home", albumPage, bundleOf("album" to Any()))

        verify(navController, never()).navigate(anyInt(), nullable(Bundle::class.java))
    }

    @Test
    fun aTapOnThePageShownIsTaken() {
        `when`(entry.id).thenReturn("albumA")
        showing(albumPage, bundleOf("album" to Any()))
        val other = bundleOf("album" to Any())

        NavigationUtil.navigate(navController, "albumA", albumPage, other)

        verify(navController).navigate(albumPage, other)
    }

    @Test
    fun aTapFromAFragmentOutsideTheGraphIsNotJudged() {
        // The player: no entry of its own, so no page covers it
        `when`(entry.id).thenReturn("albumA")
        val args = bundleOf("album" to Any())

        NavigationUtil.navigate(navController, null, albumPage, args)

        verify(navController).navigate(albumPage, args)
    }

    @Test
    fun aFailingNavigationIsSwallowed() {
        doThrow(IllegalArgumentException("unknown destination")).`when`(navController).navigate(anyInt(), any())

        NavigationUtil.navigate(navController, sheet, bundleOf("song" to Any()))
    }

    @Test
    fun noControllerOrDestinationIsANoOp() {
        NavigationUtil.navigate(null, sheet)
        `when`(navController.currentDestination).thenReturn(null)

        NavigationUtil.navigate(navController, sheet)

        verify(navController, never()).navigate(anyInt(), nullable(Bundle::class.java))
    }
}
