package app.potoq.core.designsystem.icon

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.PhotoAlbum
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.PhotoAlbum
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddToPhotos
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.HideImage
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LocationOff
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MotionPhotosOn
import androidx.compose.material.icons.rounded.North
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.PersonOff
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Camera
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material.icons.rounded.SdCardAlert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.ShoppingBasket
import androidx.compose.material.icons.rounded.South
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.TextIncrease
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.ViewColumn
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * 앱 아이콘 모음(DESIGN_SYSTEM 6장). 화면은 `Icons.*` 를 직접 쓰지 않고 여기서 개념 이름으로 꺼낸다.
 * 반짝이·로봇·뇌 계열은 일부러 없다.
 */
object PotoqIcons {
    // 하단 탭: 꺼짐 = 외곽선, 켜짐 = 채움
    val TabPhotos: ImageVector = Icons.Outlined.PhotoLibrary
    val TabPhotosSelected: ImageVector = Icons.Filled.PhotoLibrary
    val TabSearch: ImageVector = Icons.Rounded.Search
    val TabSearchSelected: ImageVector = Icons.Filled.Search
    val TabAlbums: ImageVector = Icons.Outlined.PhotoAlbum
    val TabAlbumsSelected: ImageVector = Icons.Filled.PhotoAlbum
    val TabCleanup: ImageVector = Icons.Outlined.CleaningServices
    val TabCleanupSelected: ImageVector = Icons.Filled.CleaningServices

    val Back: ImageVector = Icons.AutoMirrored.Rounded.ArrowBack
    val Close: ImageVector = Icons.Rounded.Close
    val More: ImageVector = Icons.Rounded.MoreVert
    val MoreHoriz: ImageVector = Icons.Rounded.MoreHoriz
    val Chevron: ImageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight
    val Dropdown: ImageVector = Icons.Rounded.ArrowDropDown
    val Expand: ImageVector = Icons.Rounded.ExpandMore
    val Add: ImageVector = Icons.Rounded.Add
    val Check: ImageVector = Icons.Rounded.Check
    val Search: ImageVector = Icons.Rounded.Search
    val Mic: ImageVector = Icons.Rounded.Mic
    val Sort: ImageVector = Icons.AutoMirrored.Rounded.Sort

    val Similar: ImageVector = Icons.Rounded.ImageSearch
    val Text: ImageVector = Icons.Rounded.TextFields
    val Basket: ImageVector = Icons.Rounded.ShoppingBasket
    val AddToAlbum: ImageVector = Icons.Rounded.AddToPhotos
    val Share: ImageVector = Icons.Rounded.Share
    val Edit: ImageVector = Icons.Rounded.Edit
    val Delete: ImageVector = Icons.Rounded.Delete
    val DeleteForever: ImageVector = Icons.Rounded.DeleteForever
    val Restore: ImageVector = Icons.Rounded.Restore
    val Favorite: ImageVector = Icons.Rounded.Favorite
    val FavoriteBorder: ImageVector = Icons.Rounded.FavoriteBorder
    val Sent: ImageVector = Icons.AutoMirrored.Rounded.Send
    val Compare: ImageVector = Icons.Rounded.ViewColumn
    val Archive: ImageVector = Icons.Rounded.Archive
    val Unarchive: ImageVector = Icons.Rounded.Unarchive
    val Protect: ImageVector = Icons.Rounded.Shield
    val Place: ImageVector = Icons.Rounded.Place
    val Camera: ImageVector = Icons.Rounded.PhotoCamera
    val Exposure: ImageVector = Icons.Rounded.Camera
    val SavedSearch: ImageVector = Icons.Rounded.Bookmark
    val SavedSearchFilled: ImageVector = Icons.Filled.Bookmark
    val SaveSearch: ImageVector = Icons.Rounded.BookmarkAdd
    val LocationOff: ImageVector = Icons.Rounded.LocationOff
    val Pdf: ImageVector = Icons.Rounded.PictureAsPdf
    val Period: ImageVector = Icons.Rounded.Event
    val Receipt: ImageVector = Icons.AutoMirrored.Rounded.ReceiptLong
    val Screenshot: ImageVector = Icons.Rounded.Screenshot
    val Video: ImageVector = Icons.Rounded.Videocam
    val Play: ImageVector = Icons.Rounded.PlayArrow
    val Pause: ImageVector = Icons.Rounded.Pause
    val MotionPhoto: ImageVector = Icons.Rounded.MotionPhotosOn
    val VolumeOff: ImageVector = Icons.AutoMirrored.Rounded.VolumeOff
    val VolumeOn: ImageVector = Icons.AutoMirrored.Rounded.VolumeUp
    val OpenWith: ImageVector = Icons.AutoMirrored.Rounded.OpenInNew
    val Copy: ImageVector = Icons.Rounded.ContentCopy
    val Memo: ImageVector = Icons.Rounded.EditNote
    val Image: ImageVector = Icons.Rounded.Image
    val Folder: ImageVector = Icons.Rounded.Folder
    val Recent: ImageVector = Icons.Rounded.Schedule
    val BrokenImage: ImageVector = Icons.Rounded.BrokenImage
    val Sharp: ImageVector = Icons.Rounded.CenterFocusStrong
    val Keep: ImageVector = Icons.Rounded.North
    val Discard: ImageVector = Icons.Rounded.South
    val Undo: ImageVector = Icons.AutoMirrored.Rounded.Undo
    val Info: ImageVector = Icons.Rounded.Info

    // 상태·진행
    val ModelDownload: ImageVector = Icons.Rounded.Download
    val Charging: ImageVector = Icons.Rounded.BatteryChargingFull
    val Slow: ImageVector = Icons.Rounded.HourglassTop
    val Thermal: ImageVector = Icons.Rounded.Thermostat
    val SlowMode: ImageVector = Icons.Rounded.Speed
    val Wifi: ImageVector = Icons.Rounded.Wifi
    val WifiOff: ImageVector = Icons.Rounded.WifiOff
    val StorageFull: ImageVector = Icons.Rounded.SdCardAlert
    val Done: ImageVector = Icons.Rounded.CheckCircle
    val Paused: ImageVector = Icons.Rounded.PauseCircle
    val Error: ImageVector = Icons.Rounded.Error
    val Storage: ImageVector = Icons.Rounded.Storage

    // 빈 상태
    val NoPermission: ImageVector = Icons.Rounded.HideImage
    val NoPhotos: ImageVector = Icons.Outlined.PhotoLibrary
    val NoResults: ImageVector = Icons.Rounded.SearchOff
    val NothingToClean: ImageVector = Icons.Rounded.TaskAlt

    // 설정·개인정보
    val History: ImageVector = Icons.Rounded.History
    val Privacy: ImageVector = Icons.Rounded.Shield
    val LargeScreen: ImageVector = Icons.Rounded.TextIncrease
    val Palette: ImageVector = Icons.Rounded.Palette
    val NoUpload: ImageVector = Icons.Rounded.CloudOff
    val NoLogin: ImageVector = Icons.Rounded.PersonOff
    val NoAds: ImageVector = Icons.Rounded.Block
}
