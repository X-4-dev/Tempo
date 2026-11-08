package com.cappielloantonio.tempo.ui.adapter

import android.widget.FrameLayout
import android.widget.ImageView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bumptech.glide.request.Request
import com.bumptech.glide.request.target.DrawableImageViewTarget
import com.cappielloantonio.tempo.interfaces.ClickCallback
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.read.IndexArtist
import com.cappielloantonio.tempo.service.MediaManager
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.testing.Screens
import com.cappielloantonio.tempo.util.Constants
import com.cappielloantonio.tempo.viewmodel.DownloadRows
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mockStatic

/**
 * Review COMP-11: a row waiting in the recycled-view pool, or a cover a row hides, holds no Glide
 * request and so no bitmap, as BindingListAdapter's and SongHorizontalAdapter's rows already did.
 */
@RunWith(AndroidJUnit4::class)
class CoverRecycleTest {
    private lateinit var screens: Screens
    private val click = object : ClickCallback {}

    @Before
    fun setUp() {
        screens = Screens()
    }

    @After
    fun tearDown() {
        screens.close()
    }

    private fun ImageView.request(): Request? = DrawableImageViewTarget(this).request

    private fun <VH : RecyclerView.ViewHolder> RecyclerView.Adapter<VH>.bound(position: Int): VH =
        createViewHolder(FrameLayout(screens.context), getItemViewType(position)).also { bindViewHolder(it, position) }

    private fun song(id: String, album: String) = Child(id).apply {
        title = "Song $id"
        this.album = album
        albumId = "al-$album"
        artist = "Miles Davis"
        artistId = "ar-miles"
        coverArtId = "al-$album"
        genre = "Jazz"
        year = 1959
    }

    private val songs = listOf(song("a1", "Kind of Blue"), song("a2", "Kind of Blue"), song("b1", "Blue Train"))

    @Test
    fun anAlbumRowLetsItsCoverGo() {
        val adapter = AlbumHorizontalAdapter(click).apply { setItems(listOf(AlbumID3().apply { id = "al1"; name = "A"; coverArtId = "al1" })) }
        val holder = adapter.bound(0)
        assertNotNull(holder.cover.request())

        adapter.onViewRecycled(holder)

        assertNull(holder.cover.request())
    }

    @Test
    fun aQueueRowLetsItsCoverGo() {
        mockStatic(MediaManager::class.java).use {
            val adapter = PlayerSongQueueAdapter(click).apply { setItems(songs) }
            val holder = adapter.bound(0)
            assertNotNull(holder.item.queueSongCoverImageView.request())

            adapter.onViewRecycled(holder)

            assertNull(holder.item.queueSongCoverImageView.request())
        }
    }

    @Test
    fun artistIndexRowsLetTheirCoversGo() {
        val adapter = ArtistIndexAdapter(object : ArtistIndexAdapter.Listener {
            override fun onArtist(artist: IndexArtist) {}
            override fun onArtistPlay(artist: IndexArtist) {}
            override fun onAlbum(album: AlbumRow) {}
            override fun onAlbumPlay(album: AlbumRow) {}
        })
        adapter.setItems(
            listOf(IndexArtist("ar1", "Miles", "miles", 1, "ar-ar1", "M")),
            listOf(AlbumRow(id = "al1", name = "Kind of Blue", coverArt = "al-al1")),
        )
        val artist = adapter.bound(0) as ArtistIndexAdapter.ArtistHolder
        val album = adapter.bound(2) as ArtistIndexAdapter.AlbumHolder
        assertNotNull(artist.item.artistIndexAvatar.request())
        assertNotNull(album.item.artistIndexAlbumCover.request())

        adapter.onViewRecycled(artist)
        adapter.onViewRecycled(album)

        assertNull(artist.item.artistIndexAvatar.request())
        assertNull(album.item.artistIndexAlbumCover.request())
    }

    @Test
    fun aDownloadRowLetsBothCoversGo() {
        val albums = DownloadHorizontalAdapter(click).apply { setRows(DownloadRows.of(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_ALBUM, null, songs)) }
        val albumRow = albums.bound(0)
        val tracks = DownloadHorizontalAdapter(click).apply { setRows(DownloadRows.of(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_TRACK, null, songs)) }
        val head = tracks.bound(0)
        assertNotNull(albumRow.item.itemCoverImageView.request())
        assertNotNull(head.item.groupCoverImageView.request())

        albums.onViewRecycled(albumRow)
        tracks.onViewRecycled(head)

        assertNull(albumRow.item.itemCoverImageView.request())
        assertNull(head.item.groupCoverImageView.request())
    }

    @Test
    fun aGroupHeadRedrawnKeepsItsCoversLoad() {
        // Clearing before loading again cancelled a load under way on every redraw
        val adapter = DownloadHorizontalAdapter(click).apply { setRows(DownloadRows.of(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_TRACK, null, songs)) }
        val head = adapter.bound(0)
        val loading = head.item.groupCoverImageView.request()

        adapter.bindViewHolder(head, 0)

        assertSame(loading, head.item.groupCoverImageView.request())
    }

    @Test
    fun aDownloadRowHidingItsCoversLetsThemGo() {
        val adapter = DownloadHorizontalAdapter(click).apply { setRows(DownloadRows.of(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_ALBUM, null, songs)) }
        val holder = adapter.bound(0)
        assertNotNull(holder.item.itemCoverImageView.request())

        // The same row, now a genre: its cover is hidden
        adapter.setRows(DownloadRows.of(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_GENRE, null, songs))
        adapter.bindViewHolder(holder, 0)
        assertNull("genre", holder.item.itemCoverImageView.request())

        // A song's head row shows the group cover; the next song's row, in the same group, hides it
        adapter.setRows(DownloadRows.of(Constants.DOWNLOAD_TYPE_TRACK, Constants.DOWNLOAD_TYPE_TRACK, null, songs))
        adapter.bindViewHolder(holder, 0)
        assertNotNull(holder.item.groupCoverImageView.request())
        adapter.bindViewHolder(holder, 1)
        assertNull("not the group's head", holder.item.groupCoverImageView.request())
        assertNull("a song row's own cover", holder.item.itemCoverImageView.request())
    }
}
