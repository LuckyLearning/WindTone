package com.luckylearning.windtone.playback

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.FavoriteToggle
import com.luckylearning.windtone.data.MessageBus
import com.luckylearning.windtone.data.SongIndex
import com.luckylearning.windtone.data.db.MusicDb
import com.luckylearning.windtone.data.db.SongEntity
import com.luckylearning.windtone.data.model.Song
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 系统媒体卡片收藏按钮：状态、落盘后的图标切换、认不出身份时不写库。
 * 按钮位置本身由 Media3 / 系统绘制，这里锁住「追加在三颗标准键之后、不占紧凑三槽」。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MediaFavoriteButtonsTest {

    private lateinit var context: Context
    private lateinit var db: MusicDb
    private lateinit var favorites: FavoriteToggle

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, MusicDb::class.java).build()
        favorites = FavoriteToggle(context, db, SongIndex(), MessageBus())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `收藏在上一首播放下一首之后，不占紧凑通知的三个位置`() {
        val order = MediaFavoriteButtons.notificationActionOrder(includeFavorite = true)
        assertEquals(
            listOf(
                MediaFavoriteButtons.ROLE_PREVIOUS,
                MediaFavoriteButtons.ROLE_PLAY_PAUSE,
                MediaFavoriteButtons.ROLE_NEXT,
                MediaFavoriteButtons.ROLE_FAVORITE,
            ),
            order,
        )
        assertFalse(order.take(3).contains(MediaFavoriteButtons.ROLE_FAVORITE))

        val button = MediaFavoriteButtons.button(context, MediaFavoriteButtons.Control.OFF)!!
        assertEquals(MediaFavoriteButtons.ACTION, button.sessionCommand!!.customAction)
        assertTrue(MediaFavoriteButtons.reservesCompactTransportSlots(button))
        assertEquals(1, MediaFavoriteButtons.layoutFor(context, MediaFavoriteButtons.Control.OFF).size)
    }

    @Test
    fun `已收藏是实心，未收藏是空心`() {
        val on = MediaFavoriteButtons.button(context, MediaFavoriteButtons.Control.ON)!!
        val off = MediaFavoriteButtons.button(context, MediaFavoriteButtons.Control.OFF)!!
        assertEquals(androidx.media3.session.CommandButton.ICON_HEART_FILLED, on.icon)
        assertEquals(androidx.media3.session.CommandButton.ICON_HEART_UNFILLED, off.icon)
        assertEquals(R.drawable.media3_icon_heart_filled, on.iconResId)
        assertEquals(R.drawable.media3_icon_heart_unfilled, off.iconResId)
        assertEquals(context.getString(R.string.cd_unfavorite), on.displayName.toString())
        assertEquals(context.getString(R.string.cd_favorite), off.displayName.toString())
        assertTrue(on.icon != off.icon)
        assertTrue(context.getDrawable(R.drawable.media3_icon_heart_filled) != null)
        assertTrue(context.getDrawable(R.drawable.media3_icon_heart_unfilled) != null)
    }

    @Test
    fun `没有当前曲不放按钮；认不出身份仍显示且文案是无法收藏`() {
        assertNull(MediaFavoriteButtons.button(context, MediaFavoriteButtons.Control.ABSENT))
        assertTrue(MediaFavoriteButtons.layoutFor(context, MediaFavoriteButtons.Control.ABSENT).isEmpty())

        val unknown = MediaFavoriteButtons.button(context, MediaFavoriteButtons.Control.UNAVAILABLE)!!
        assertEquals(androidx.media3.session.CommandButton.ICON_HEART_UNFILLED, unknown.icon)
        assertEquals(context.getString(R.string.tile_favorite_unavailable), unknown.displayName.toString())
        assertTrue(unknown.isEnabled)
    }

    @Test
    fun `槽位预留保持上一首和下一首不被自定义动作占用`() {
        val extras = MediaFavoriteButtons.slotReservationExtras()
        assertEquals(
            "android.media.playback.ALWAYS_RESERVE_SPACE_FOR.ACTION_SKIP_TO_PREVIOUS",
            MediaFavoriteButtons.SLOT_RESERVATION_SKIP_TO_PREV,
        )
        assertEquals(
            "android.media.playback.ALWAYS_RESERVE_SPACE_FOR.ACTION_SKIP_TO_NEXT",
            MediaFavoriteButtons.SLOT_RESERVATION_SKIP_TO_NEXT,
        )
        assertTrue(extras.getBoolean(MediaFavoriteButtons.SLOT_RESERVATION_SKIP_TO_PREV))
        assertTrue(extras.getBoolean(MediaFavoriteButtons.SLOT_RESERVATION_SKIP_TO_NEXT))
    }

    @Test
    fun `切换收藏后按钮从空心变为实心再变回`() = runBlocking {
        val uri = "content://media/external/audio/media/7"
        val songId = db.songDao().insert(
            SongEntity(uri = uri, source = "MEDIA_STORE", title = "孤独患者"),
        )
        favorites = FavoriteToggle(context, db, SongIndex().also {
            it.rebuild(
                listOf(
                    Song(
                        id = 7L,
                        uri = Uri.parse(uri),
                        title = "孤独患者",
                        artist = "陈奕迅",
                        album = null,
                        dbId = songId,
                    ),
                ),
            )
        }, MessageBus())

        suspend fun control() = MediaFavoriteButtons.controlFor(hasCurrentItem = true, favorite = favorites.isFavorite(uri))

        assertEquals(MediaFavoriteButtons.Control.OFF, control())
        assertEquals(
            androidx.media3.session.CommandButton.ICON_HEART_UNFILLED,
            MediaFavoriteButtons.button(context, control())!!.icon,
        )

        val turnedOn = favorites.toggleByMediaId(uri, "孤独患者")
        assertEquals(MediaFavoriteButtons.Tap.Toggled(true), MediaFavoriteButtons.interpret(uri, turnedOn))
        assertEquals(MediaFavoriteButtons.Control.ON, control())
        assertEquals(
            androidx.media3.session.CommandButton.ICON_HEART_FILLED,
            MediaFavoriteButtons.button(context, control())!!.icon,
        )

        val turnedOff = favorites.toggleByMediaId(uri, "孤独患者")
        assertEquals(MediaFavoriteButtons.Tap.Toggled(false), MediaFavoriteButtons.interpret(uri, turnedOff))
        assertEquals(MediaFavoriteButtons.Control.OFF, control())
        assertFalse(db.songStateDao().favoriteOf(songId)!!)
    }

    @Test
    fun `认不出身份时不落盘也不崩`() = runBlocking {
        val mediaId = "content://media/external/audio/media/999"
        assertNull(favorites.toggleByMediaId(mediaId))
        assertNull(favorites.isFavorite(mediaId))
        assertEquals(
            MediaFavoriteButtons.Control.UNAVAILABLE,
            MediaFavoriteButtons.controlFor(hasCurrentItem = true, favorite = null),
        )
        assertEquals(
            MediaFavoriteButtons.Tap.Unrecognized,
            MediaFavoriteButtons.interpret(mediaId, toggled = null),
        )
        assertEquals(MediaFavoriteButtons.Tap.NoTrack, MediaFavoriteButtons.interpret(null, null))
        assertEquals(MediaFavoriteButtons.Tap.NoTrack, MediaFavoriteButtons.interpret("  ", null))
        assertEquals(
            MediaFavoriteButtons.Control.ABSENT,
            MediaFavoriteButtons.controlFor(hasCurrentItem = false, favorite = null),
        )
    }
}
