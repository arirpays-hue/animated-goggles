package com.sonify.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import com.arthenica.ffmpegkit.FFmpegKit
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.palette.graphics.Palette
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// =========================================================================
// 1. קטלוג 36 כלי ההמרה והאולפן המתקדמים (Audio / Video / Image & PDF / Social & Utils)
// =========================================================================

enum class ProToolCategory(val labelHe: String, val labelEn: String) {
    ALL("הכל (80)", "All (80)"),
    AUDIO("אודיו (24)", "Audio (24)"),
    VIDEO("וידאו (27)", "Video (27)"),
    IMAGE_PDF("תמונות ו-PDF (15)", "Image & PDF (15)"),
    SOCIAL_UTILS("אנדרואיד 17 ויוצרים (14)", "Android 17 & Creators (14)")
}

enum class ProToolId(
    val category: ProToolCategory,
    val titleHe: String,
    val titleEn: String,
    val descHe: String,
    val descEn: String,
    val badge: String
) {
    // --- Category A: Audio Studio (11) ---
    AUDIO_PITCH_TEMPO(ProToolCategory.AUDIO, "שינוי טון ומהירות", "Pitch & Tempo", "שינוי פיץ' (-12..+12) בנפרד ממהירות", "Shift pitch & speed independently", "PITCH"),
    AUDIO_SILENCE_REMOVE(ProToolCategory.AUDIO, "מסיר שתיקות חכם", "Silence Remover", "חותך הפסקות שקטות מפודקאסטים והקלטות", "Auto-cut silent gaps from audio", "AUTO"),
    AUDIO_VOLUME_BOOST(ProToolCategory.AUDIO, "בוסטר ווליום 400%", "Volume Booster", "הגברת שמע עד +18dB עם מגביל עיוותים", "Boost up to +18dB with limiter", "BOOST"),
    AUDIO_5BAND_EQ(ProToolCategory.AUDIO, "אקולייזר 5 ערוצים", "5-Band File EQ", "שריפת באס/מיד/טרבל ישירות לקובץ", "Burn 5-band EQ curve into file", "EQ"),
    AUDIO_REVERB_ECHO(ProToolCategory.AUDIO, "הד ואולם קונצרטים", "Reverb & Echo", "אולם, אצטדיון, מערה, חדר ודיליי קצבי", "Hall, Stadium, Cave & Echo presets", "FX"),
    AUDIO_VOCAL_TOOL(ProToolCategory.AUDIO, "קריוקי / בידוד שירה", "Karaoke / Vocals", "הסרת שירה מהמרכז או הדגשת קול בלבד", "Remove vocals or isolate voice", "VOCAL"),
    AUDIO_8D_SPATIAL(ProToolCategory.AUDIO, "ממיר אודיו 8D", "8D Spatial Audio", "צליל מסתובב 360° מותאם לאוזניות", "360° rotating headphone spatial FX", "8D"),
    AUDIO_DENOISE_VOICE(ProToolCategory.AUDIO, "מנקה רעשים וקול", "AI Voice De-Noise", "ניקוי רעשי מיקרופון ורוח + איזון פודקאסט", "Clean mic noise + broadcast voice", "CLEAN"),
    AUDIO_LOOPER(ProToolCategory.AUDIO, "לופר אודיו (x2–x10)", "Audio Looper", "הכפלת שיר או אפקט ל-2 עד 10 חזרות", "Repeat audio cleanly 2x to 10x", "LOOP"),
    AUDIO_AUTO_SPLIT(ProToolCategory.AUDIO, "פיצול אודיו לפרקים", "Auto Split Parts", "חלוקת קובץ ארוך אוטומטית כל N שניות/דקות", "Split long audio into equal parts", "SPLIT"),
    AUDIO_ID3_EDITOR(ProToolCategory.AUDIO, "עורך תגיות ועטיפה", "ID3 & Cover Editor", "שינוי שם, אמן, אלבום ועטיפה ללא קידוד מחדש", "Edit tags & cover art losslessly", "TAGS"),
    AUDIO_NIGHTCORE_SLOWED(ProToolCategory.AUDIO, "נייטקור ו-Slowed+Reverb", "Nightcore / Slowed+", "פריסטים ויראליים: Nightcore, Slowed+Reverb, Daycore", "Viral Nightcore, Slowed+Reverb & Daycore", "VIRAL"),
    AUDIO_SUB_BASS(ProToolCategory.AUDIO, "מאיץ Sub-Bass ומועדון", "Sub-Bass Booster", "הגברת תת-באס עמוק 45–90Hz עם מגביל עיוותים", "Deep 45–90Hz sub-bass with limiter", "SUB"),
    AUDIO_STEREO_TOOLS(ProToolCategory.AUDIO, "הרחבת סטריאו / מונו", "Stereo Width & Mono", "במה רחבה, איחוד מונו או החלפת ערוץ ימין/שמאל", "Ultra-wide stereo, mono sum or L/R swap", "WIDE"),
    AUDIO_LUFS_MASTER(ProToolCategory.AUDIO, "מאסטרינג EBU R128", "LUFS Auto Master", "נרמול מדויק ל-Spotify (-14), פודקאסט (-16) ומועדון (-9)", "Broadcast EBU R128 loudness mastering", "LUFS"),
    AUDIO_VOICE_CHANGER(ProToolCategory.AUDIO, "משנה קול ואפקטים", "Voice Changer FX", "רובוט, צ'יפמאנק, מפלצת עמוקה, רדיו 1950 וטלפון", "Robot, Chipmunk, Deep, Radio & Phone FX", "VOICE"),
    AUDIO_RINGTONE_STUDIO(ProToolCategory.AUDIO, "סטודיו רינגטונים והתראות", "Ringtone Studio", "איתור שיא אוטומטי 15–40 שנ' + Fade ל-M4R/MP3", "Auto-peak ringtone & alert maker", "RING"),
    AUDIO_ANALOG_WARMTH(ProToolCategory.AUDIO, "חום ויניל / ריכוך צרידות", "Analog Warmth & De-Ess", "צליל ויניל וקלטת חם או ריכוך צרידות גבוהים", "Warm vinyl/tape tone or smooth de-esser", "WARM"),
    AUDIO_CROSSFADE_DJ(ProToolCategory.AUDIO, "מיזוג DJ עם Crossfade", "DJ Crossfade Mix", "חיבור חלק של 2+ שירים מהתור עם מעבר 2–8 שנ'", "Seamlessly crossfade 2+ songs in queue", "DJ"),
    AUDIO_CHANNEL_SPLIT(ProToolCategory.AUDIO, "פיצול ערוצי L / R / Side", "Split Stereo Channels", "חילוץ ערוץ שמאל, ימין, אמצע (Mid) או צדדים (Side)", "Extract Left, Right, Mid or Side stems", "L/R"),
    AUDIO_WAVEFORM_VIDEO(ProToolCategory.AUDIO, "וידאו גלי סאונד HD", "Waveform Video HD", "הפיכת שיר לסרטון HD/9:16 עם גל קול או ספקטרום חי", "Turn audio into live waveform/spectrum MP4", "WAVE"),
    AUDIO_VIDEO_TO_AUDIO(ProToolCategory.AUDIO, "המרת וידאו לאודיו", "Video → Audio Pro", "חילוץ פסקול מכל וידאו ל-MP3 320k, WAV, FLAC, M4A או OPUS", "Extract crisp MP3/WAV/FLAC/M4A from any video", "V→A"),
    AUDIO_BATCH_VIDEO_TO_MP3(ProToolCategory.AUDIO, "חילוץ אודיו באצווה מוידאו", "Batch Video → Audio", "המרת כל הסרטונים בתור לאודיו בלחיצה אחת", "Extract audio from all queued videos at once", "BATCH"),
    AUDIO_UNDERWATER_LOFI(ProToolCategory.AUDIO, "אפקט תת-ימי / Lo-Fi", "Underwater & Lo-Fi", "צליל עמום מחוץ למסיבה, תת-ימי או Lo-Fi רך ומרגיע", "Muffled party wall, underwater & soft Lo-Fi FX", "LOFI"),

    // --- Category B: Video Studio (11) ---
    VIDEO_EXACT_MB(ProToolCategory.VIDEO, "דחיסה לגודל מדויק", "Exact MB Compress", "דחיסת וידאו ל-5/8/15/25/50MB בדיוק", "Compress video to target MB size", "SIZE"),
    VIDEO_WATERMARK(ProToolCategory.VIDEO, "סימן מים / לוגו", "Watermark & Logo", "הוספת טקסט בעברית או תמונת לוגו בפינה", "Overlay RTL text or logo PNG", "LOGO"),
    VIDEO_BOOMERANG(ProToolCategory.VIDEO, "בומרנג ולופ לרילס", "Boomerang & Loop", "קדימה+אחורה חלק או לופ 2x/3x/4x", "Forward-reverse boomerang or loop", "BOOM"),
    VIDEO_SPLIT_PIP(ProToolCategory.VIDEO, "מסך מפוצל / PiP", "Split Screen / PiP", "2 סרטונים זה לצד זה או וידאו בפינה", "Side-by-side or Picture-in-Picture", "2-VID"),
    VIDEO_BLUR_FIT(ProToolCategory.VIDEO, "רקע מטושטש ל-9:16", "Blur BG Fit (Reels)", "התאמה לטיקטוק/רילס עם רקע מטושטש יפה", "Fit 16:9 into 9:16 with blur BG", "9:16"),
    VIDEO_SLIDESHOW(ProToolCategory.VIDEO, "מצגת תמונות לוידאו", "Photos to Video", "תמונות מהגלריה + שיר רקע ← סרטון HD", "Turn gallery photos + music to MP4", "SLIDE"),
    VIDEO_TO_FRAMES(ProToolCategory.VIDEO, "וידאו ← רצף תמונות", "Video to Frames", "חילוץ אוטומטי של עד 20 תמונות HD מסרטון", "Extract sequence of HD frames", "JPGs"),
    VIDEO_REVERSE(ProToolCategory.VIDEO, "היפוך וידאו אחורה", "Reverse Video", "הרצת סרטון ושמע מהסוף להתחלה", "Play video & audio backwards", "REV"),
    VIDEO_SLOWMO_TIME(ProToolCategory.VIDEO, "סלואו-מו / טיים-לאפס", "Slow-Mo & Timelapse", "האטה 0.25x או האצה מטורפת עד 8x", "0.25x slow-mo up to 8x timelapse", "SPEED"),
    VIDEO_BURN_SRT(ProToolCategory.VIDEO, "הטמעת כתוביות SRT", "Burn SRT Subtitles", "צריבת קובץ כתוביות .srt ישירות לסרטון", "Hardcode .srt subtitles on video", "SRT"),
    VIDEO_COLOR_GRADE(ProToolCategory.VIDEO, "צבע, בהירות וחדות", "Color & Sharpen", "תיקון בהירות, ניגודיות, רוויה וחדות", "Brightness, contrast, sat & sharp", "GRADE"),
    VIDEO_STABILIZE(ProToolCategory.VIDEO, "מייצב וידאו (Deshake)", "Video Stabilizer", "ייצוב צילום רועד ביד באמצעות מנוע Deshake", "Smooth shaky handheld video footage", "STAB"),
    VIDEO_FPS_CONVERT(ProToolCategory.VIDEO, "ממיר קצב פריימים FPS", "FPS Converter", "המרה ל-24fps קולנועי, 30fps או 60fps חלק", "Convert to 24fps Cinema, 30 or 60fps", "FPS"),
    VIDEO_ASPECT_CROP(ProToolCategory.VIDEO, "חיתוך יחס מסך ועיגון", "Smart Aspect Crop", "חיתוך ל-9:16/1:1/4:5/21:9 עם עיגון עליון/מרכז/תחתון", "Crop ratio with Top/Center/Bottom anchor", "CROP"),
    VIDEO_ROTATE_FLIP(ProToolCategory.VIDEO, "סיבוב ומראה לוידאו", "Rotate & Mirror", "סיבוב 90°/180°/270° ומראה אופקית או אנכית", "Rotate 90/180/270 & horizontal/vertical flip", "ROT"),
    VIDEO_KEN_BURNS(ProToolCategory.VIDEO, "זום קולנועי (Ken Burns)", "Ken Burns Motion", "אנימציית זום-אין/אאוט חלקה לתמונה או קליפ", "Smooth cinematic zoom-in/out motion MP4", "ZOOM"),
    VIDEO_CINEMA_BARS(ProToolCategory.VIDEO, "פסי קולנוע 21:9 ו-Grain", "Cinema Letterbox", "פסים שחורים 21:9, וינייט קולנועי ומרקם פילם", "21:9 cinema bars, vignette & film grain", "21:9"),
    VIDEO_CREATIVE_FX(ProToolCategory.VIDEO, "אפקטים: VHS/Glitch/Neon", "Creative Video FX", "VHS רטרו, Glitch RGB, קווי ניאון, תרמי ופיקסלים", "Retro VHS, RGB Glitch, Neon Edge & Pixel", "VFX"),
    VIDEO_PRIVACY_BLUR(ProToolCategory.VIDEO, "טשטוש פרטיות ופנים", "Privacy Blur Video", "טשטוש/פיקסול אזור עליון, מרכזי, תחתון או מלא", "Blur or pixelate region for privacy", "BLUR"),
    VIDEO_REC_HUD(ProToolCategory.VIDEO, "חותמת מצלמה REC HUD", "Camcorder REC HUD", "הוספת מסגרת מצלמה, נקודת REC אדומה ותאריך", "Add retro camcorder REC overlay & date", "REC"),
    VIDEO_FREEZE_FRAME(ProToolCategory.VIDEO, "הקפאת רגע (Freeze)", "Freeze Frame Moment", "עצירת הסרטון ברגע שבחרת ל-2 עד 5 שניות דרמטיות", "Pause & hold any video moment for 2–5s", "HOLD"),
    VIDEO_MUTE_MIX(ProToolCategory.VIDEO, "השתקה / החלפת פסקול", "Mute & Audio Mix", "השתקת וידאו או מיקס פסקול חדש עם עוצמה מותאמת", "Mute video or mix/replace soundtrack", "MIX"),
    VIDEO_HDR_TO_SDR(ProToolCategory.VIDEO, "המרת HDR10 ל-SDR", "HDR10 → SDR Fix", "תיקון צבעים דהויים בצילומי 10-bit מאנדרואיד 15–17", "Tonemap 10-bit HLG/PQ HDR to vivid SDR", "HDR"),
    VIDEO_CAPCUT_TEXT_OVERLAY(ProToolCategory.VIDEO, "כותרות וכתוביות CapCut", "Timed RTL Titles", "הוספת כותרת מעוצבת בעברית/אנגלית עם סגנון וזמן הופעה", "Burn styled Hebrew/English titles with timing", "TEXT"),
    VIDEO_SPEED_RAMP(ProToolCategory.VIDEO, "עקומת מהירות Velocity", "Velocity Speed Ramp", "אפקט CapCut ויראלי: רגיל ← סלואו-מו ← פאנץ' מהיר", "Viral CapCut velocity montage ramp effect", "RAMP"),
    VIDEO_CHROMA_KEY(ProToolCategory.VIDEO, "מסך ירוק / כחול", "Chroma Key Green BG", "הסרת רקע ירוק או כחול והחלפה בתמונה מהגלריה", "Remove green/blue screen & swap background", "KEY"),
    VIDEO_BEAT_MONTAGE(ProToolCategory.VIDEO, "מונטאז' קצבי (Beat Sync)", "Beat-Sync Montage", "סרטון קצבי מהיר (0.4–1.2 שנ' לתמונה) עם שיר רקע", "Fast beat-cut photo montage with music", "BEAT"),

    // --- Category C: Image & PDF Lab (7) ---
    IMG_CONVERT(ProToolCategory.IMAGE_PDF, "ממיר פורמט תמונות", "Image Converter", "המרת אצווה ל-JPG, PNG, WEBP, BMP, GIF", "Batch convert JPG/PNG/WEBP/BMP", "IMG"),
    IMG_COMPRESS(ProToolCategory.IMAGE_PDF, "דוחס ומקטין תמונות", "Image Compressor", "הקטנת משקל ושינוי רזולוציה חכם", "Shrink file size & resize cleanly", "KB"),
    IMG_TO_PDF(ProToolCategory.IMAGE_PDF, "תמונות ← מסמך PDF", "Images to PDF", "איחוד תמונה או עשרות תמונות ל-PDF אחד", "Combine gallery photos into 1 PDF", "PDF"),
    PDF_TO_IMAGES(ProToolCategory.IMAGE_PDF, "PDF ← תמונות HD", "PDF to HD Images", "המרת כל עמודי PDF לתמונות PNG/JPG", "Render every PDF page as HD image", "PAGES"),
    IMG_COLLAGE(ProToolCategory.IMAGE_PDF, "יוצר קולאז' תמונות", "Photo Collage", "חיבור 2–4 תמונות לגריד מעוצב אחד", "Stitch 2–4 photos into 1 grid", "GRID"),
    IMG_FX_EDITOR(ProToolCategory.IMAGE_PDF, "עורך ופילטרי תמונה", "Image FX & Stamp", "שחור-לבן, ספיה, סיבוב, מראה וטקסט עברי", "B&W, sepia, rotate, flip & stamp", "EDIT"),
    IMG_COLOR_PALETTE(ProToolCategory.IMAGE_PDF, "מחלץ צבעי HEX", "Color Palette HEX", "שליפת 6 צבעים דומיננטיים מתמונה", "Extract 6 dominant HEX colors", "HEX"),
    IMG_REMOVE_BG(ProToolCategory.IMAGE_PDF, "הסרת רקע ל-PNG שקוף", "Remove BG (PNG)", "חיתוך אובייקט/דמות מרקע ל-PNG שקוף או צבעוני", "Smart subject cutout to transparent PNG", "CUTBG"),
    IMG_CROP_AVATAR(ProToolCategory.IMAGE_PDF, "חיתוך יחס ואווטאר עגול", "Crop & Circle Avatar", "חיתוך 1:1/4:5/9:16/16:9 או תמונת פרופיל עגולה PNG", "Exact aspect crop or circular PNG avatar", "AVTR"),
    IMG_PRIVACY_BLUR(ProToolCategory.IMAGE_PDF, "טשטוש פרטיות וסטורי", "Blur & Story Frame", "פיקסול אזור רגיש או מסגור לסטורי 9:16 מטושטש", "Pixelate privacy area or 9:16 blur frame", "PRIV"),
    IMG_POLAROID_CARD(ProToolCategory.IMAGE_PDF, "מסגרת פולארויד וכרטיס", "Polaroid & Card", "עיצוב פולארויד קלאסי/שחור יוקרתי עם כיתוב עברי", "Instant Polaroid or dark frame + RTL text", "CARD"),
    IMG_WATERMARK_BATCH(ProToolCategory.IMAGE_PDF, "סימן מים באצווה לתמונות", "Batch Photo Watermark", "הטבעת טקסט עברי או לוגו בפינה על עשרות תמונות", "Stamp RTL text or logo on multiple photos", "MARK"),
    IMG_IG_GRID_SPLIT(ProToolCategory.IMAGE_PDF, "פיצול תמונה לגריד 3×3", "IG Grid Splitter", "חיתוך תמונה אחת ל-3×1, 2×2 או 3×3 לאינסטגרם", "Slice 1 image into 3×1, 2×2 or 3×3 tiles", "3x3"),
    IMG_MEME_CREATOR(ProToolCategory.IMAGE_PDF, "יוצר ממים וכותרות RTL", "RTL Meme Studio", "כותרות עליונה ותחתונה מודגשות עם קו מתאר שחור", "Bold outlined top/bottom meme captions", "MEME"),
    PDF_MERGE_COMPRESS(ProToolCategory.IMAGE_PDF, "איחוד וכיווץ קבצי PDF", "Merge & Compress PDF", "איחוד מספר קבצי PDF למסמך אחד דחוס ונקי", "Combine & compress multiple PDF files", "MPDF"),

    // --- Category D: Social & Utilities (7) ---
    SOC_WHATSAPP(ProToolCategory.SOCIAL_UTILS, "אופטימיזציה לוואטסאפ", "WhatsApp Video", "התאמה מושלמת (<15MB, 720p H.264)", "Perfect WhatsApp <15MB H.264", "WA"),
    SOC_TIKTOK_REELS(ProToolCategory.SOCIAL_UTILS, "ייצוא טיקטוק / רילס", "TikTok / Reels HD", "1080x1920 + צבעים חיים + שמע -14 LUFS", "1080x1920 vibrant + loudnorm", "REELS"),
    SOC_DISCORD(ProToolCategory.SOCIAL_UTILS, "דחיסה לדיסקורד", "Discord 8/25MB", "דחיסה מדויקת למגבלת 8MB או 25MB", "Exact fit for Discord 8MB/25MB", "DISC"),
    SOC_STICKER_WEBP(ProToolCategory.SOCIAL_UTILS, "מדבקה מונפשת 512px", "Animated Sticker", "המרת וידאו לסטיקר מונפש 512x512", "512x512 animated WebP/GIF sticker", "512"),
    UTIL_STRIP_META(ProToolCategory.SOCIAL_UTILS, "ניקוי מטא-דאטה ו-GPS", "Privacy Stripper", "הסרת GPS ופרטים מזהים מווידאו/אודיו/תמונה", "Remove GPS & EXIF/metadata tags", "SAFE"),
    UTIL_MEDIA_INFO(ProToolCategory.SOCIAL_UTILS, "מנתח קבצים וקודקים", "Media Inspector", "בדיקת קודק, Bitrate, FPS, רזולוציה ותגיות", "Inspect codecs, bitrate, FPS & tags", "INFO"),
    UTIL_MULTI_BUNDLE(ProToolCategory.SOCIAL_UTILS, "המרה ל-3 פורמטים יחד", "Multi-Format Pack", "ייצוא במקביל ל-MP3+M4A+WAV או MP4+GIF+MP3", "Export 3 formats in a single tap", "x3"),
    A17_HEVC_AV1_ENC(ProToolCategory.SOCIAL_UTILS, "קידוד HEVC H.265 / VP9", "Android 17 HEVC/VP9", "דחיסת חומרה מתקדמת (חצי משקל!) + בדיקת קודקי מכשיר", "Next-gen H.265/VP9 half-size video encode", "H265"),
    SOC_LIVE_WALLPAPER(ProToolCategory.SOCIAL_UTILS, "רקע חי למסך נעילה", "Lockscreen Wallpaper", "ייצוא 9:16 חלק 60fps מושתק מושלם לרקע נעילה", "Smooth muted 9:16 lockscreen video loop", "WALL"),
    SOC_YT_THUMBNAIL(ProToolCategory.SOCIAL_UTILS, "מחולל טאמבנייל HD", "HD Thumbnail Studio", "פוסטר 1280×720 מפריים וידאו/תמונה + כותרת ותגית", "1280×720 YouTube/Reels cover + RTL title", "THUMB"),
    UTIL_CHAPTER_SPLIT(ProToolCategory.SOCIAL_UTILS, "פיצול לפי פרקי זמן", "Chapter List Split", "הדבקת רשימת פרקים (0:00 Intro, 1:25 Drop) ← קבצים", "Paste timestamp chapters to split into files", "CHAP"),
    SOC_CREATOR_PACK_X4(ProToolCategory.SOCIAL_UTILS, "חבילת יוצר x4 בלחיצה", "Creator Export x4", "Reels 9:16 + WhatsApp + MP3 + טאמבנייל יחד", "Reels + WhatsApp + MP3 + Thumbnail in 1 tap", "x4"),
    UTIL_LOUDNESS_AUDIT(ProToolCategory.SOCIAL_UTILS, "מנתח LUFS וחומרת 17", "LUFS & Android 17 HW", "מדידת עוצמת LUFS/פסגות + סריקת קודקי חומרה במכשיר", "Measure EBU R128 LUFS + Android 17 HW codecs", "AUDIT"),
    UTIL_OPEN_CAPCUT_STUDIO(ProToolCategory.SOCIAL_UTILS, "עורך CapCut רב-ערוצי", "CapCut Pro Studio", "פתיחת מסך העריכה המתקדם: פיצול, מעברים, טקסט, מדבקות ואודיו", "Open full multi-track CapCut-style editor", "EDIT")
}

enum class ImageOutputFormat(val ext: String, val label: String, val mime: String) {
    JPG("jpg", "JPG", "image/jpeg"),
    PNG("png", "PNG", "image/png"),
    WEBP("webp", "WEBP", "image/webp"),
    BMP("bmp", "BMP", "image/bmp"),
    GIF("gif", "GIF", "image/gif")
}

enum class ReverbRoomPreset(val labelHe: String, val labelEn: String, val filterExpr: String) {
    ROOM("חדר אולפן", "Studio Room", "aecho=0.8:0.85:28:0.32"),
    HALL("אולם קונצרטים", "Concert Hall", "aecho=0.8:0.88:55|95:0.42|0.28"),
    STADIUM("אצטדיון ענק", "Stadium", "aecho=0.8:0.9:90|160:0.48|0.34"),
    CAVE("מערה עמוקה", "Deep Cave", "aecho=0.8:0.92:120|220:0.55|0.40"),
    RHYTHM_DELAY("דיליי קצבי", "Rhythm Echo", "aecho=0.85:0.75:260|520:0.45|0.28")
}

enum class WatermarkPosition(val labelHe: String, val labelEn: String, val overlayExpr: String) {
    TOP_LEFT("שמאל למעלה", "Top Left", "24:24"),
    TOP_RIGHT("ימין למעלה", "Top Right", "W-w-24:24"),
    BOTTOM_LEFT("שמאל למטה", "Bottom Left", "24:H-h-24"),
    BOTTOM_RIGHT("ימין למטה", "Bottom Right", "W-w-24:H-h-24"),
    CENTER("מרכז", "Center", "(W-w)/2:(H-h)/2")
}

enum class ImageFxFilter(val labelHe: String, val labelEn: String) {
    NONE("רגיל", "Normal"),
    GRAYSCALE("שחור-לבן", "B&W"),
    SEPIA("ספיה וינטג'", "Sepia"),
    HIGH_CONTRAST("ניגודיות חדה", "High Contrast"),
    WARM("חם קולנועי", "Warm"),
    COOL("קר ניאון", "Cool"),
    INVERT("נגטיב", "Invert")
}

data class MediaInspectorReport(
    val fileName: String,
    val fileSizeBytes: Long,
    val durationMs: Long,
    val mimeType: String,
    val isVideo: Boolean,
    val width: Int,
    val height: Int,
    val videoCodec: String,
    val videoFps: String,
    val audioCodec: String,
    val sampleRateHz: Int,
    val channels: Int,
    val bitrateKbps: Int,
    val title: String,
    val artist: String,
    val album: String,
    val hasCoverArt: Boolean
)

data class LoudnessAndHardwareReport(
    val integratedLufs: String,
    val loudnessRangeLu: String,
    val truePeakDbfs: String,
    val recommendationHe: String,
    val recommendationEn: String,
    val androidVersionLabel: String,
    val hwCodecsSummary: String,
    val supportsHevcHw: Boolean,
    val supportsAv1Hw: Boolean,
    val supportsVp9Hw: Boolean
)

// =========================================================================
// 2. מנוע ביצוע כל 36 הכלים המתקדמים (FFmpeg 8.1 JNI + Android Graphics/PDF/Palette)
// =========================================================================

object SonifyProToolsEngine {

    private fun runFfmpeg(
        ctrl: SonifyMediaConverterController,
        args: List<String>,
        expectedDurMs: Long,
        stepIdx: Int,
        totalSteps: Int,
        label: String
    ): Pair<Boolean, String> {
        return ConverterFfmpegRuntime.executeWithProgress(
            context = ctrl.appContext,
            args = args,
            expectedDurationMs = expectedDurMs.coerceAtLeast(1000L),
            onProcessCreated = { ctrl.registerActiveProcess(it) },
            onSessionCreated = { ctrl.registerActiveFfmpegSession(it) },
            onProgress = { f, spd, eta -> ctrl.reportToolProgress(stepIdx, totalSteps, label, f, spd, eta) }
        )
    }

    // ---------------------------------------------------------------------
    // א. כלי אודיו מתקדמים (Audio Filter Runner + Looper + Auto-Split + Lossless ID3)
    // ---------------------------------------------------------------------
    fun runAudioFilterTool(
        ctrl: SonifyMediaConverterController,
        item: ConverterInputFile,
        tagSuffix: String,
        filterChain: String,
        targetFormat: ConverterAudioFormat,
        bitrateKbps: Int = 256,
        preserveMeta: Boolean = true
    ) {
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        val outName = "${base}_${tagSuffix}.${targetFormat.ext}"
        ctrl.launchProToolTask(outName) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) {
                return@launchProToolTask Pair(false, "כלי זה דורש מנוע FFmpeg פעיל")
            }
            val inFile = ctrl.copyToolUri(item.uri, "pt_a_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת הקובץ")
            val srcMeta = if (preserveMeta) ConverterMetadataPreserver.extractSourceMetadata(ctrl.appContext, item.uri, inFile) else SourceMediaMetadata()
            val covFile = if (preserveMeta && srcMeta.coverJpegBytes != null && targetFormat.supportsCoverArt) {
                File(ctrl.tempWorkDir, "pt_cov_${System.currentTimeMillis()}.jpg").apply { writeBytes(srcMeta.coverJpegBytes) }
            } else null
            val outFile = File(ctrl.tempWorkDir, "pt_out_${System.currentTimeMillis()}.${targetFormat.ext}")
            var verified: File? = null
            try {
                val args = mutableListOf("-y", "-i", inFile.absolutePath)
                if (covFile != null) {
                    args.addAll(listOf("-i", covFile.absolutePath, "-map", "0:a:0", "-map", "1:v:0", "-c:v", "copy", "-disposition:v:0", "attached_pic"))
                } else {
                    args.addAll(listOf("-vn", "-map", "0:a:0"))
                }
                if (preserveMeta) args.addAll(listOf("-map_metadata", "0"))
                if (filterChain.isNotBlank()) args.addAll(listOf("-af", filterChain))
                val enc = ConverterFfmpegRuntime.pickBestEncoder(targetFormat.preferredEncoders, "aac")
                args.addAll(listOf("-c:a", enc))
                if (!targetFormat.isLossless) args.addAll(listOf("-b:a", "${bitrateKbps.coerceIn(64, 320)}k"))
                if (targetFormat == ConverterAudioFormat.MP3) args.addAll(listOf("-id3v2_version", "3", "-write_id3v1", "1"))
                if (targetFormat == ConverterAudioFormat.M4R) args.addAll(listOf("-f", "ipod"))
                args.add(outFile.absolutePath)

                val (ok, err) = runFfmpeg(ctrl, args, item.durationMs, 0, 1, outName)
                if (ok && outFile.exists() && outFile.length() > 256L) {
                    val ready = if (preserveMeta) {
                        ConverterMetadataPreserver.ensureOutputMetadataAndCover(outFile, targetFormat.ext, srcMeta, ctrl.tempWorkDir).also { verified = it }
                    } else outFile
                    val saved = ctrl.exportToolFile(ready, outName, targetFormat.mime, isVideo = false, isImage = false, formatLabel = "$tagSuffix ${targetFormat.label}")
                    Pair(saved != null, if (saved != null) "נשמר: ${saved.savedLocation}" else "שגיאה בשמירה")
                } else {
                    Pair(false, err)
                }
            } finally {
                inFile.delete(); covFile?.delete(); outFile.delete(); verified?.delete()
            }
        }
    }

    fun runAudioLooper(
        ctrl: SonifyMediaConverterController,
        item: ConverterInputFile,
        loopCount: Int,
        targetFormat: ConverterAudioFormat
    ) {
        val reps = loopCount.coerceIn(2, 10)
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        val outName = "${base}_LOOPx${reps}.${targetFormat.ext}"
        ctrl.launchProToolTask(outName) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val inFile = ctrl.copyToolUri(item.uri, "lp_in_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת הקובץ")
            val outFile = File(ctrl.tempWorkDir, "lp_out_${System.currentTimeMillis()}.${targetFormat.ext}")
            try {
                val enc = ConverterFfmpegRuntime.pickBestEncoder(targetFormat.preferredEncoders, "libmp3lame")
                val args = mutableListOf(
                    "-y", "-stream_loop", "${reps - 1}", "-i", inFile.absolutePath,
                    "-vn", "-map", "0:a:0", "-map_metadata", "0", "-c:a", enc
                )
                if (!targetFormat.isLossless) args.addAll(listOf("-b:a", "256k"))
                if (targetFormat == ConverterAudioFormat.MP3) args.addAll(listOf("-id3v2_version", "3", "-write_id3v1", "1"))
                args.add(outFile.absolutePath)
                val (ok, err) = runFfmpeg(ctrl, args, item.durationMs * reps, 0, 1, outName)
                if (ok && outFile.exists() && outFile.length() > 256L) {
                    val saved = ctrl.exportToolFile(outFile, outName, targetFormat.mime, false, false, "LOOPx$reps")
                    Pair(saved != null, if (saved != null) "נשמר: ${saved.savedLocation}" else "שגיאה בשמירה")
                } else Pair(false, err)
            } finally {
                inFile.delete(); outFile.delete()
            }
        }
    }

    fun runAutoSplitAudio(
        ctrl: SonifyMediaConverterController,
        item: ConverterInputFile,
        segmentSec: Int,
        targetFormat: ConverterAudioFormat
    ) {
        val segDur = segmentSec.coerceIn(10, 1800)
        val totalSec = (item.durationMs / 1000.0).coerceAtLeast(1.0)
        val numParts = kotlin.math.ceil(totalSec / segDur.toDouble()).toInt().coerceIn(1, 30)
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        ctrl.launchProToolTask("מפצל ל-$numParts חלקים...", totalSteps = numParts) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val inFile = ctrl.copyToolUri(item.uri, "as_in_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת הקובץ")
            val enc = ConverterFfmpegRuntime.pickBestEncoder(targetFormat.preferredEncoders, "libmp3lame")
            var okCount = 0
            try {
                for (i in 0 until numParts) {
                    if (ctrl.isCancelledNow()) break
                    val startS = i * segDur
                    val partName = "${base}_Part${i + 1}.${targetFormat.ext}"
                    val outFile = File(ctrl.tempWorkDir, "as_p${i}_${System.currentTimeMillis()}.${targetFormat.ext}")
                    val args = mutableListOf(
                        "-y", "-ss", "$startS", "-i", inFile.absolutePath, "-t", "$segDur",
                        "-vn", "-map", "0:a:0", "-map_metadata", "0", "-c:a", enc
                    )
                    if (!targetFormat.isLossless) args.addAll(listOf("-b:a", "192k"))
                    args.add(outFile.absolutePath)
                    val (ok, _) = runFfmpeg(ctrl, args, segDur * 1000L, i, numParts, partName)
                    if (ok && outFile.exists() && outFile.length() > 256L) {
                        val saved = ctrl.exportToolFile(outFile, partName, targetFormat.mime, false, false, "PART ${targetFormat.label}")
                        if (saved != null) okCount++
                    }
                    outFile.delete()
                }
                Pair(okCount > 0, "פוצלו ונשמרו $okCount/$numParts פרקים!")
            } finally {
                inFile.delete()
            }
        }
    }

    fun runLosslessId3TagEditor(
        ctrl: SonifyMediaConverterController,
        item: ConverterInputFile,
        title: String,
        artist: String,
        album: String,
        genre: String,
        year: String,
        newCoverUri: Uri?
    ) {
        val ext = ctrl.cleanFileExt(item.displayName).let { if (it in setOf("mp3", "m4a", "flac", "ogg", "wav")) it else "mp3" }
        val mime = ConverterAudioFormat.entries.firstOrNull { it.ext == ext }?.mime ?: "audio/mpeg"
        val base = ctrl.cleanFileName(title.ifBlank { item.displayName.substringBeforeLast(".") })
        val outName = "${base}_TAGGED.$ext"
        ctrl.launchProToolTask(outName) {
            val inFile = ctrl.copyToolUri(item.uri, "tag_in_${System.currentTimeMillis()}.$ext")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת הקובץ")
            val oldMeta = ConverterMetadataPreserver.extractSourceMetadata(ctrl.appContext, item.uri, inFile)
            val coverBytes = newCoverUri?.let { ConverterMetadataPreserver.decodeUriToCleanJpeg(ctrl.appContext, it) } ?: oldMeta.coverJpegBytes
            val newMeta = SourceMediaMetadata(
                title = title.trim().ifBlank { oldMeta.title },
                artist = artist.trim().ifBlank { oldMeta.artist },
                album = album.trim().ifBlank { oldMeta.album },
                albumArtist = artist.trim().ifBlank { oldMeta.albumArtist },
                genre = genre.trim().ifBlank { oldMeta.genre },
                year = year.trim().ifBlank { oldMeta.year },
                coverJpegBytes = coverBytes
            )
            val outFile = File(ctrl.tempWorkDir, "tag_out_${System.currentTimeMillis()}.$ext")
            var verified: File? = null
            try {
                if (ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) {
                    val covF = coverBytes?.let { b ->
                        File(ctrl.tempWorkDir, "tag_cov_${System.currentTimeMillis()}.jpg").apply { writeBytes(b) }
                    }
                    val args = mutableListOf("-y", "-i", inFile.absolutePath)
                    if (covF != null && ext in setOf("mp3", "m4a", "flac")) {
                        args.addAll(listOf("-i", covF.absolutePath, "-map", "0:a:0", "-map", "1:v:0", "-c:v", "copy", "-disposition:v:0", "attached_pic"))
                    } else {
                        args.addAll(listOf("-map", "0:a:0", "-vn"))
                    }
                    args.addAll(listOf("-c:a", "copy"))
                    if (ext == "mp3") args.addAll(listOf("-id3v2_version", "3", "-write_id3v1", "1"))
                    if (newMeta.title.isNotBlank()) args.addAll(listOf("-metadata", "title=${newMeta.title}"))
                    if (newMeta.artist.isNotBlank()) args.addAll(listOf("-metadata", "artist=${newMeta.artist}"))
                    if (newMeta.album.isNotBlank()) args.addAll(listOf("-metadata", "album=${newMeta.album}"))
                    if (newMeta.genre.isNotBlank()) args.addAll(listOf("-metadata", "genre=${newMeta.genre}"))
                    if (newMeta.year.isNotBlank()) args.addAll(listOf("-metadata", "date=${newMeta.year}"))
                    args.add(outFile.absolutePath)
                    val (ok, _) = runFfmpeg(ctrl, args, item.durationMs, 0, 1, outName)
                    covF?.delete()
                    if (!ok || !outFile.exists()) inFile.copyTo(outFile, overwrite = true)
                } else {
                    inFile.copyTo(outFile, overwrite = true)
                }
                val ready = ConverterMetadataPreserver.ensureOutputMetadataAndCover(outFile, ext, newMeta, ctrl.tempWorkDir).also { verified = it }
                val saved = ctrl.exportToolFile(ready, outName, mime, false, false, "TAGGED ${ext.uppercase()}")
                Pair(saved != null, if (saved != null) "התגיות והעטיפה נשמרו: ${saved.savedLocation}" else "שגיאה בשמירה")
            } finally {
                inFile.delete(); outFile.delete(); verified?.delete()
            }
        }
    }

    // ---------------------------------------------------------------------
    // ב. כלי וידאו מתקדמים (Exact MB, Watermark, Boomerang, Split/PiP, Blur-Fit, Slideshow, Frames, SRT, Grade)
    // ---------------------------------------------------------------------
    fun runExactMbVideoCompressor(
        ctrl: SonifyMediaConverterController,
        item: ConverterInputFile,
        targetMb: Float,
        maxHeightPx: Int,
        muteAudio: Boolean
    ) {
        val safeMb = targetMb.coerceIn(1f, 500f)
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        val outName = "${base}_${safeMb.roundToInt()}MB.mp4"
        ctrl.launchProToolTask(outName) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val inFile = ctrl.copyToolUri(item.uri, "cmp_in_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת הקובץ")
            val outFile = File(ctrl.tempWorkDir, "cmp_out_${System.currentTimeMillis()}.mp4")
            try {
                val durSec = (item.durationMs / 1000.0).coerceAtLeast(2.0)
                val audioK = if (muteAudio) 0 else if (safeMb <= 10f) 96 else 128
                val totalK = ((safeMb * 8192.0 * 0.94) / durSec).toInt()
                val videoK = (totalK - audioK).coerceIn(180, 12000)

                val args = mutableListOf("-y", "-i", inFile.absolutePath, "-map_metadata", "0")
                val vf = if (maxHeightPx > 0) "scale=-2:'min($maxHeightPx,ih)'" else "scale=trunc(iw/2)*2:trunc(ih/2)*2"
                args.addAll(listOf("-vf", vf))
                val vEnc = ConverterFfmpegRuntime.pickBestEncoder(ConverterVideoFormat.MP4.preferredVideoEncoders, "mpeg4")
                ctrl.appendVideoEnc(args, vEnc, ConverterVideoQuality.BALANCED, videoK, ConverterVideoFormat.MP4)
                args.addAll(listOf("-pix_fmt", "yuv420p"))
                if (muteAudio || !MediaTimelineExtractor.fileHasAudioTrack(inFile)) args.add("-an")
                else {
                    val aEnc = ConverterFfmpegRuntime.pickBestEncoder(listOf("aac"), "aac")
                    args.addAll(listOf("-c:a", aEnc, "-b:a", "${audioK}k"))
                }
                args.addAll(listOf("-movflags", "+faststart", outFile.absolutePath))
                val (ok, err) = runFfmpeg(ctrl, args, item.durationMs, 0, 1, outName)
                if (ok && outFile.exists() && outFile.length() > 1024L) {
                    val saved = ctrl.exportToolFile(outFile, outName, "video/mp4", true, false, "${safeMb.roundToInt()}MB MP4")
                    Pair(saved != null, if (saved != null) "נדחס ונשמר (${String.format("%.1f", outFile.length() / 1048576.0)}MB): ${saved.savedLocation}" else "שגיאה בשמירה")
                } else Pair(false, err)
            } finally {
                inFile.delete(); outFile.delete()
            }
        }
    }

    fun runVideoWatermarkTool(
        ctrl: SonifyMediaConverterController,
        item: ConverterInputFile,
        watermarkText: String,
        logoUri: Uri?,
        position: WatermarkPosition,
        opacity: Float,
        textSizeScale: Float
    ) {
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        val outName = "${base}_WM.mp4"
        ctrl.launchProToolTask(outName) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val inFile = ctrl.copyToolUri(item.uri, "wm_in_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת הקובץ")
            val overlayPng = File(ctrl.tempWorkDir, "wm_ov_${System.currentTimeMillis()}.png")
            val outFile = File(ctrl.tempWorkDir, "wm_out_${System.currentTimeMillis()}.mp4")
            try {
                // Render crisp transparent PNG watermark via Android Canvas (100% Hebrew RTL + Emoji + Logo support!)
                val built = renderWatermarkOverlayPng(ctrl.appContext, overlayPng, watermarkText, logoUri, opacity, textSizeScale)
                if (!built) return@launchProToolTask Pair(false, "הזן טקסט סימן מים או בחר תמונת לוגו")

                val hasAudio = MediaTimelineExtractor.fileHasAudioTrack(inFile)
                val args = mutableListOf(
                    "-y", "-i", inFile.absolutePath, "-i", overlayPng.absolutePath,
                    "-filter_complex", "[0:v][1:v]overlay=${position.overlayExpr}:format=auto,scale=trunc(iw/2)*2:trunc(ih/2)*2[outv]",
                    "-map", "[outv]"
                )
                if (hasAudio) args.addAll(listOf("-map", "0:a:0", "-c:a", "copy")) else args.add("-an")
                val vEnc = ConverterFfmpegRuntime.pickBestEncoder(ConverterVideoFormat.MP4.preferredVideoEncoders, "mpeg4")
                ctrl.appendVideoEnc(args, vEnc, ConverterVideoQuality.HIGH, 0, ConverterVideoFormat.MP4)
                args.addAll(listOf("-pix_fmt", "yuv420p", "-movflags", "+faststart", outFile.absolutePath))
                val (ok, err) = runFfmpeg(ctrl, args, item.durationMs, 0, 1, outName)
                if (ok && outFile.exists() && outFile.length() > 1024L) {
                    val saved = ctrl.exportToolFile(outFile, outName, "video/mp4", true, false, "WM MP4")
                    Pair(saved != null, if (saved != null) "נשמר: ${saved.savedLocation}" else "שגיאה בשמירה")
                } else Pair(false, err)
            } finally {
                inFile.delete(); overlayPng.delete(); outFile.delete()
            }
        }
    }

    private fun renderWatermarkOverlayPng(
        context: Context,
        dest: File,
        text: String,
        logoUri: Uri?,
        opacity: Float,
        sizeScale: Float
    ): Boolean {
        val alphaInt = (opacity.coerceIn(0.15f, 1.0f) * 255f).roundToInt()
        if (logoUri != null) {
            val raw = runCatching { context.contentResolver.openInputStream(logoUri)?.use { BitmapFactory.decodeStream(it) } }.getOrNull()
                ?: return false
            val targetW = (180 * sizeScale.coerceIn(0.5f, 2.0f)).roundToInt().coerceIn(80, 420)
            val targetH = ((raw.height.toFloat() / raw.width.coerceAtLeast(1)) * targetW).roundToInt().coerceIn(40, 420)
            val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { alpha = alphaInt }
            c.drawBitmap(raw, null, RectF(0f, 0f, targetW.toFloat(), targetH.toFloat()), p)
            raw.recycle()
            FileOutputStream(dest).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
            return true
        }
        val clean = text.trim()
        if (clean.isBlank()) return false
        val txtPx = (40f * sizeScale.coerceIn(0.6f, 2.0f)).coerceIn(24f, 88f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = txtPx
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            color = AndroidColor.WHITE
        }
        val textW = paint.measureText(clean).roundToInt().coerceIn(60, 1000)
        val padX = 28
        val padY = 18
        val bmpW = ((textW + padX * 2) + 1) and -2
        val bmpH = (((txtPx * 1.45f).roundToInt() + padY * 2) + 1) and -2
        val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.argb((alphaInt * 0.45f).roundToInt(), 8, 12, 22)
        }
        c.drawRoundRect(RectF(0f, 0f, bmpW.toFloat(), bmpH.toFloat()), 18f, 18f, bgPaint)
        paint.alpha = alphaInt
        paint.setShadowLayer(4f, 2f, 2f, AndroidColor.argb(alphaInt, 0, 0, 0))
        val fm = paint.fontMetrics
        val baseline = (bmpH - (fm.descent + fm.ascent)) * 0.5f
        c.drawText(clean, padX.toFloat(), baseline, paint)
        FileOutputStream(dest).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        return true
    }

    fun runBoomerangOrLoopVideo(
        ctrl: SonifyMediaConverterController,
        item: ConverterInputFile,
        isBoomerang: Boolean,
        repeatCount: Int
    ) {
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        val tag = if (isBoomerang) "BOOMERANG" else "LOOPx$repeatCount"
        val outName = "${base}_${tag}.mp4"
        ctrl.launchProToolTask(outName) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val inFile = ctrl.copyToolUri(item.uri, "bm_in_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת הקובץ")
            val outFile = File(ctrl.tempWorkDir, "bm_out_${System.currentTimeMillis()}.mp4")
            try {
                val args = mutableListOf("-y")
                val vEnc = ConverterFfmpegRuntime.pickBestEncoder(ConverterVideoFormat.MP4.preferredVideoEncoders, "mpeg4")
                if (isBoomerang) {
                    // Forward + Reverse seamless boomerang (caps to 8s source to stay fast & RAM-safe!)
                    args.addAll(
                        listOf(
                            "-t", "8", "-i", inFile.absolutePath,
                            "-filter_complex", "[0:v]scale=trunc(iw/2)*2:trunc(ih/2)*2,split[f][r];[r]reverse[rv];[f][rv]concat=n=2:v=1:a=0[outv]",
                            "-map", "[outv]", "-an"
                        )
                    )
                    ctrl.appendVideoEnc(args, vEnc, ConverterVideoQuality.HIGH, 0, ConverterVideoFormat.MP4)
                    args.addAll(listOf("-pix_fmt", "yuv420p", "-movflags", "+faststart", outFile.absolutePath))
                } else {
                    val reps = repeatCount.coerceIn(2, 6)
                    args.addAll(listOf("-stream_loop", "${reps - 1}", "-i", inFile.absolutePath, "-c", "copy", "-movflags", "+faststart", outFile.absolutePath))
                }
                val (ok, err) = runFfmpeg(ctrl, args, item.durationMs * 2L, 0, 1, outName)
                if (ok && outFile.exists() && outFile.length() > 1024L) {
                    val saved = ctrl.exportToolFile(outFile, outName, "video/mp4", true, false, tag)
                    Pair(saved != null, if (saved != null) "נשמר: ${saved.savedLocation}" else "שגיאה בשמירה")
                } else Pair(false, err)
            } finally {
                inFile.delete(); outFile.delete()
            }
        }
    }

    fun runSplitScreenOrPipVideo(
        ctrl: SonifyMediaConverterController,
        video1: ConverterInputFile,
        video2: ConverterInputFile,
        mode: String // "HSTACK", "VSTACK", "PIP"
    ) {
        val base = ctrl.cleanFileName(video1.displayName.substringBeforeLast("."))
        val outName = "${base}_${mode}.mp4"
        ctrl.launchProToolTask(outName) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val f1 = ctrl.copyToolUri(video1.uri, "sp1_${System.currentTimeMillis()}.${ctrl.cleanFileExt(video1.displayName)}")
            val f2 = ctrl.copyToolUri(video2.uri, "sp2_${System.currentTimeMillis()}.${ctrl.cleanFileExt(video2.displayName)}")
            val outFile = File(ctrl.tempWorkDir, "sp_out_${System.currentTimeMillis()}.mp4")
            try {
                if (f1 == null || f2 == null) return@launchProToolTask Pair(false, "בחר 2 קבצי וידאו")
                val fc = when (mode) {
                    "VSTACK" -> "[0:v]scale=720:640:force_original_aspect_ratio=increase,crop=720:640,fps=30[v0];[1:v]scale=720:640:force_original_aspect_ratio=increase,crop=720:640,fps=30[v1];[v0][v1]vstack=inputs=2[outv]"
                    "PIP" -> "[0:v]scale=1280:720:force_original_aspect_ratio=decrease,pad=1280:720:(ow-iw)/2:(oh-ih)/2,fps=30[bg];[1:v]scale=380:-2,fps=30[fg];[bg][fg]overlay=W-w-28:H-h-28:shortest=1[outv]"
                    else -> "[0:v]scale=640:720:force_original_aspect_ratio=increase,crop=640:720,fps=30[v0];[1:v]scale=640:720:force_original_aspect_ratio=increase,crop=640:720,fps=30[v1];[v0][v1]hstack=inputs=2[outv]"
                }
                val hasAudio = MediaTimelineExtractor.fileHasAudioTrack(f1)
                val args = mutableListOf("-y", "-i", f1.absolutePath, "-i", f2.absolutePath, "-filter_complex", fc, "-map", "[outv]")
                if (hasAudio) {
                    val aEnc = ConverterFfmpegRuntime.pickBestEncoder(listOf("aac"), "aac")
                    args.addAll(listOf("-map", "0:a:0", "-c:a", aEnc, "-b:a", "160k"))
                } else args.add("-an")
                val vEnc = ConverterFfmpegRuntime.pickBestEncoder(ConverterVideoFormat.MP4.preferredVideoEncoders, "mpeg4")
                ctrl.appendVideoEnc(args, vEnc, ConverterVideoQuality.HIGH, 0, ConverterVideoFormat.MP4)
                args.addAll(listOf("-pix_fmt", "yuv420p", "-shortest", "-movflags", "+faststart", outFile.absolutePath))
                val (ok, err) = runFfmpeg(ctrl, args, min(video1.durationMs, video2.durationMs).coerceAtLeast(2000L), 0, 1, outName)
                if (ok && outFile.exists() && outFile.length() > 1024L) {
                    val saved = ctrl.exportToolFile(outFile, outName, "video/mp4", true, false, mode)
                    Pair(saved != null, if (saved != null) "נשמר: ${saved.savedLocation}" else "שגיאה בשמירה")
                } else Pair(false, err)
            } finally {
                f1?.delete(); f2?.delete(); outFile.delete()
            }
        }
    }

    fun runVideoBlurBackgroundFit(
        ctrl: SonifyMediaConverterController,
        item: ConverterInputFile,
        ratio: ConverterAspectRatio,
        blurStrength: Int
    ) {
        val outW = if (ratio.w > 0) ratio.w else 720
        val outH = if (ratio.h > 0) ratio.h else 1280
        val blur = blurStrength.coerceIn(6, 40)
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        val outName = "${base}_BLUR_${outW}x${outH}.mp4"
        ctrl.launchProToolTask(outName) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val inFile = ctrl.copyToolUri(item.uri, "bf_in_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת הקובץ")
            val outFile = File(ctrl.tempWorkDir, "bf_out_${System.currentTimeMillis()}.mp4")
            try {
                val fc = "[0:v]scale=${outW}:${outH}:force_original_aspect_ratio=increase,crop=${outW}:${outH},boxblur=${blur}:2[bg];" +
                    "[0:v]scale=${outW}:${outH}:force_original_aspect_ratio=decrease[fg];" +
                    "[bg][fg]overlay=(W-w)/2:(H-h)/2[outv]"
                val hasAudio = MediaTimelineExtractor.fileHasAudioTrack(inFile)
                val args = mutableListOf("-y", "-i", inFile.absolutePath, "-filter_complex", fc, "-map", "[outv]")
                if (hasAudio) args.addAll(listOf("-map", "0:a:0", "-c:a", "copy")) else args.add("-an")
                val vEnc = ConverterFfmpegRuntime.pickBestEncoder(ConverterVideoFormat.MP4.preferredVideoEncoders, "mpeg4")
                ctrl.appendVideoEnc(args, vEnc, ConverterVideoQuality.HIGH, 0, ConverterVideoFormat.MP4)
                args.addAll(listOf("-pix_fmt", "yuv420p", "-movflags", "+faststart", outFile.absolutePath))
                val (ok, err) = runFfmpeg(ctrl, args, item.durationMs, 0, 1, outName)
                if (ok && outFile.exists() && outFile.length() > 1024L) {
                    val saved = ctrl.exportToolFile(outFile, outName, "video/mp4", true, false, "BLUR MP4")
                    Pair(saved != null, if (saved != null) "נשמר: ${saved.savedLocation}" else "שגיאה בשמירה")
                } else Pair(false, err)
            } finally {
                inFile.delete(); outFile.delete()
            }
        }
    }

    fun runPhotoSlideshowToVideo(
        ctrl: SonifyMediaConverterController,
        imageUris: List<Uri>,
        musicUri: Uri?,
        secPerPhoto: Float,
        ratio: ConverterAspectRatio
    ) {
        if (imageUris.isEmpty()) { ctrl.showToolBanner("בחר לפחות תמונה אחת מהגלריה"); return }
        val outW = if (ratio.w > 0) ratio.w else 1080
        val outH = if (ratio.h > 0) ratio.h else 1920
        val durEach = secPerPhoto.coerceIn(1f, 10f)
        val outName = "Sonify_Slideshow_${System.currentTimeMillis() % 100000}.mp4"
        ctrl.launchProToolTask(outName) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val slideFiles = mutableListOf<File>()
            val musicFile = musicUri?.let { ctrl.copyToolUri(it, "sl_mus_${System.currentTimeMillis()}.mp3") }
            val outFile = File(ctrl.tempWorkDir, "sl_out_${System.currentTimeMillis()}.mp4")
            try {
                // Pre-render each photo into clean exact-size PNG frame (with blurred backdrop if aspect differs!)
                imageUris.take(25).forEachIndexed { idx, uri ->
                    val bmp = runCatching { ctrl.appContext.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } }.getOrNull()
                    if (bmp != null) {
                        val canvasBmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                        val c = Canvas(canvasBmp)
                        c.drawColor(AndroidColor.rgb(8, 12, 20))
                        // Fit centered preserving aspect ratio
                        val scale = min(outW.toFloat() / bmp.width.coerceAtLeast(1), outH.toFloat() / bmp.height.coerceAtLeast(1))
                        val dw = bmp.width * scale
                        val dh = bmp.height * scale
                        val left = (outW - dw) * 0.5f
                        val top = (outH - dh) * 0.5f
                        c.drawBitmap(bmp, null, RectF(left, top, left + dw, top + dh), Paint(Paint.FILTER_BITMAP_FLAG))
                        bmp.recycle()
                        val f = File(ctrl.tempWorkDir, "slide_${System.currentTimeMillis()}_$idx.png")
                        FileOutputStream(f).use { canvasBmp.compress(Bitmap.CompressFormat.PNG, 92, it) }
                        canvasBmp.recycle()
                        slideFiles.add(f)
                    }
                }
                if (slideFiles.isEmpty()) return@launchProToolTask Pair(false, "לא ניתן לטעון את התמונות")

                val args = mutableListOf("-y")
                slideFiles.forEach { sf ->
                    args.addAll(listOf("-loop", "1", "-t", String.format(Locale.US, "%.2f", durEach), "-i", sf.absolutePath))
                }
                if (musicFile != null) args.addAll(listOf("-i", musicFile.absolutePath))

                val fc = buildString {
                    slideFiles.indices.forEach { i -> append("[$i:v]fps=24,setsar=1[v$i];") }
                    slideFiles.indices.forEach { i -> append("[v$i]") }
                    append("concat=n=${slideFiles.size}:v=1:a=0[outv]")
                }
                args.addAll(listOf("-filter_complex", fc, "-map", "[outv]"))
                if (musicFile != null) {
                    val aEnc = ConverterFfmpegRuntime.pickBestEncoder(listOf("aac"), "aac")
                    args.addAll(listOf("-map", "${slideFiles.size}:a:0", "-c:a", aEnc, "-b:a", "192k", "-shortest"))
                } else {
                    args.add("-an")
                }
                val vEnc = ConverterFfmpegRuntime.pickBestEncoder(ConverterVideoFormat.MP4.preferredVideoEncoders, "mpeg4")
                ctrl.appendVideoEnc(args, vEnc, ConverterVideoQuality.HIGH, 0, ConverterVideoFormat.MP4)
                args.addAll(listOf("-pix_fmt", "yuv420p", "-movflags", "+faststart", outFile.absolutePath))

                val totalMs = (slideFiles.size * durEach * 1000f).toLong()
                val (ok, err) = runFfmpeg(ctrl, args, totalMs, 0, 1, outName)
                if (ok && outFile.exists() && outFile.length() > 1024L) {
                    val saved = ctrl.exportToolFile(outFile, outName, "video/mp4", true, false, "SLIDESHOW")
                    Pair(saved != null, if (saved != null) "מצגת נשמרה: ${saved.savedLocation}" else "שגיאה בשמירה")
                } else Pair(false, err)
            } finally {
                slideFiles.forEach { it.delete() }; musicFile?.delete(); outFile.delete()
            }
        }
    }

    fun runVideoToFrameSequence(
        ctrl: SonifyMediaConverterController,
        item: ConverterInputFile,
        intervalSec: Float,
        maxFrames: Int,
        asPng: Boolean
    ) {
        val durSec = (item.durationMs / 1000f).coerceAtLeast(1f)
        val step = intervalSec.coerceAtLeast(0.5f)
        val count = min(maxFrames.coerceIn(2, 24), (durSec / step).toInt().coerceAtLeast(1))
        val ext = if (asPng) "png" else "jpg"
        val mime = if (asPng) "image/png" else "image/jpeg"
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        ctrl.launchProToolTask("מחלץ $count תמונות...", totalSteps = count) {
            val inFile = ctrl.copyToolUri(item.uri, "fr_in_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת הווידאו")
            var okCount = 0
            try {
                for (i in 0 until count) {
                    if (ctrl.isCancelledNow()) break
                    val tSec = (i * step).coerceIn(0f, (durSec - 0.1f).coerceAtLeast(0f))
                    val fName = "${base}_F${i + 1}_${tSec.roundToInt()}s.$ext"
                    val outF = File(ctrl.tempWorkDir, "fr_${i}_${System.currentTimeMillis()}.$ext")
                    val (ok, _) = NativeAndroidMediaFallback.extractFrameNative(inFile, tSec, asPng, outF)
                    if (ok && outF.exists()) {
                        val saved = ctrl.exportToolFile(outF, fName, mime, false, true, ext.uppercase())
                        if (saved != null) okCount++
                    }
                    outF.delete()
                    ctrl.reportToolProgress(i, count, fName, 1f)
                }
                Pair(okCount > 0, "חולצו ונשמרו $okCount/$count תמונות HD בגלריה!")
            } finally {
                inFile.delete()
            }
        }
    }

    fun runVideoTransformTool(
        ctrl: SonifyMediaConverterController,
        item: ConverterInputFile,
        tag: String,
        vfChain: String,
        afChain: String,
        muteAudio: Boolean = false
    ) {
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        val outName = "${base}_${tag}.mp4"
        ctrl.launchProToolTask(outName) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val inFile = ctrl.copyToolUri(item.uri, "vt_in_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת הקובץ")
            val outFile = File(ctrl.tempWorkDir, "vt_out_${System.currentTimeMillis()}.mp4")
            try {
                val args = mutableListOf("-y", "-i", inFile.absolutePath, "-map_metadata", "0")
                val fullVf = if (vfChain.isNotBlank()) "$vfChain,scale=trunc(iw/2)*2:trunc(ih/2)*2" else "scale=trunc(iw/2)*2:trunc(ih/2)*2"
                args.addAll(listOf("-vf", fullVf))
                val vEnc = ConverterFfmpegRuntime.pickBestEncoder(ConverterVideoFormat.MP4.preferredVideoEncoders, "mpeg4")
                ctrl.appendVideoEnc(args, vEnc, ConverterVideoQuality.HIGH, 0, ConverterVideoFormat.MP4)
                args.addAll(listOf("-pix_fmt", "yuv420p"))
                val hasAudio = !muteAudio && MediaTimelineExtractor.fileHasAudioTrack(inFile)
                if (hasAudio) {
                    if (afChain.isNotBlank()) args.addAll(listOf("-af", afChain))
                    val aEnc = ConverterFfmpegRuntime.pickBestEncoder(listOf("aac"), "aac")
                    args.addAll(listOf("-c:a", aEnc, "-b:a", "160k"))
                } else args.add("-an")
                args.addAll(listOf("-movflags", "+faststart", outFile.absolutePath))
                val (ok, err) = runFfmpeg(ctrl, args, item.durationMs, 0, 1, outName)
                if (ok && outFile.exists() && outFile.length() > 1024L) {
                    val saved = ctrl.exportToolFile(outFile, outName, "video/mp4", true, false, "$tag MP4")
                    Pair(saved != null, if (saved != null) "נשמר: ${saved.savedLocation}" else "שגיאה בשמירה")
                } else Pair(false, err)
            } finally {
                inFile.delete(); outFile.delete()
            }
        }
    }

    fun runBurnSrtSubtitles(
        ctrl: SonifyMediaConverterController,
        item: ConverterInputFile,
        srtUri: Uri
    ) {
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        val outName = "${base}_SUB.mp4"
        ctrl.launchProToolTask(outName) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val inFile = ctrl.copyToolUri(item.uri, "srt_v_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
            val srtFile = ctrl.copyToolUri(srtUri, "subs_${System.currentTimeMillis()}.srt")
            val outFile = File(ctrl.tempWorkDir, "srt_out_${System.currentTimeMillis()}.mp4")
            try {
                if (inFile == null || srtFile == null) return@launchProToolTask Pair(false, "בחר וידאו וקובץ כתוביות .srt")
                val safePath = srtFile.absolutePath.replace("\\", "\\\\").replace(":", "\\:").replace("'", "\\'")
                val args = mutableListOf(
                    "-y", "-i", inFile.absolutePath,
                    "-vf", "subtitles='$safePath',scale=trunc(iw/2)*2:trunc(ih/2)*2"
                )
                val vEnc = ConverterFfmpegRuntime.pickBestEncoder(ConverterVideoFormat.MP4.preferredVideoEncoders, "mpeg4")
                ctrl.appendVideoEnc(args, vEnc, ConverterVideoQuality.HIGH, 0, ConverterVideoFormat.MP4)
                args.addAll(listOf("-pix_fmt", "yuv420p"))
                if (MediaTimelineExtractor.fileHasAudioTrack(inFile)) args.addAll(listOf("-c:a", "copy")) else args.add("-an")
                args.addAll(listOf("-movflags", "+faststart", outFile.absolutePath))
                val (ok, err) = runFfmpeg(ctrl, args, item.durationMs, 0, 1, outName)
                if (ok && outFile.exists() && outFile.length() > 1024L) {
                    val saved = ctrl.exportToolFile(outFile, outName, "video/mp4", true, false, "SUB MP4")
                    Pair(saved != null, if (saved != null) "כתוביות הוטמעו: ${saved.savedLocation}" else "שגיאה בשמירה")
                } else Pair(false, err)
            } finally {
                inFile?.delete(); srtFile?.delete(); outFile.delete()
            }
        }
    }

    // ---------------------------------------------------------------------
    // ג. כלי תמונות ו-PDF (Convert, Compress, Images->PDF, PDF->Images, Collage, FX, Palette)
    // ---------------------------------------------------------------------
    fun runBatchImageConvertAndFx(
        ctrl: SonifyMediaConverterController,
        imageUris: List<Uri>,
        targetFmt: ImageOutputFormat,
        qualityPct: Int = 90,
        maxDimensionPx: Int = 0, // 0 = Original
        rotateDeg: Int = 0,
        flipH: Boolean = false,
        fx: ImageFxFilter = ImageFxFilter.NONE,
        stampText: String = "",
        tagLabel: String = targetFmt.label
    ) {
        if (imageUris.isEmpty()) { ctrl.showToolBanner("בחר לפחות תמונה אחת"); return }
        ctrl.launchProToolTask("מעבד ${imageUris.size} תמונות...", totalSteps = imageUris.size) {
            var okCount = 0
            for ((idx, uri) in imageUris.withIndex()) {
                if (ctrl.isCancelledNow()) break
                val origName = queryDisplayName(ctrl.appContext, uri).substringBeforeLast(".").ifBlank { "Image_${idx + 1}" }
                val outName = "${ctrl.cleanFileName(origName)}_${tagLabel}.${targetFmt.ext}"
                val rawBmp = runCatching {
                    ctrl.appContext.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                }.getOrNull() ?: continue

                var working = applyImageTransformsAndFx(rawBmp, maxDimensionPx, rotateDeg, flipH, fx, stampText)
                if (working !== rawBmp) rawBmp.recycle()

                val outFile = File(ctrl.tempWorkDir, "img_${idx}_${System.currentTimeMillis()}.${targetFmt.ext}")
                val written = runCatching {
                    when (targetFmt) {
                        ImageOutputFormat.JPG -> FileOutputStream(outFile).use { working.compress(Bitmap.CompressFormat.JPEG, qualityPct.coerceIn(15, 100), it) }
                        ImageOutputFormat.PNG -> FileOutputStream(outFile).use { working.compress(Bitmap.CompressFormat.PNG, 100, it) }
                        ImageOutputFormat.WEBP -> {
                            val fmt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY
                            else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
                            FileOutputStream(outFile).use { working.compress(fmt, qualityPct.coerceIn(15, 100), it) }
                        }
                        ImageOutputFormat.BMP -> writeBmp24(working, outFile)
                        ImageOutputFormat.GIF -> {
                            val tmpPng = File(ctrl.tempWorkDir, "ig_${idx}.png")
                            FileOutputStream(tmpPng).use { working.compress(Bitmap.CompressFormat.PNG, 100, it) }
                            val res = runFfmpeg(ctrl, listOf("-y", "-i", tmpPng.absolutePath, outFile.absolutePath), 1000L, idx, imageUris.size, outName)
                            tmpPng.delete()
                            res.first
                        }
                    }
                }.getOrDefault(false)
                working.recycle()

                if (written && outFile.exists() && outFile.length() > 100L) {
                    val saved = ctrl.exportToolFile(outFile, outName, targetFmt.mime, false, true, tagLabel)
                    if (saved != null) okCount++
                }
                outFile.delete()
                ctrl.reportToolProgress(idx, imageUris.size, outName, 1f)
            }
            Pair(okCount > 0, "הומרו ונשמרו $okCount/${imageUris.size} תמונות בגלריה!")
        }
    }

    private fun applyImageTransformsAndFx(
        src: Bitmap,
        maxDim: Int,
        rotateDeg: Int,
        flipH: Boolean,
        fx: ImageFxFilter,
        stampText: String
    ): Bitmap {
        val m = Matrix()
        if (flipH) m.postScale(-1f, 1f)
        if (rotateDeg != 0) m.postRotate(rotateDeg.toFloat())
        val base = if (!m.isIdentity) Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true) else src
        val scaled = if (maxDim > 0 && max(base.width, base.height) > maxDim) {
            val s = maxDim.toFloat() / max(base.width, base.height).toFloat()
            Bitmap.createScaledBitmap(base, (base.width * s).roundToInt().coerceAtLeast(32), (base.height * s).roundToInt().coerceAtLeast(32), true)
                .also { if (base !== src) base.recycle() }
        } else base

        if (fx == ImageFxFilter.NONE && stampText.isBlank()) return scaled
        val out = Bitmap.createBitmap(scaled.width, scaled.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val cm = ColorMatrix()
        when (fx) {
            ImageFxFilter.NONE -> Unit
            ImageFxFilter.GRAYSCALE -> cm.setSaturation(0f)
            ImageFxFilter.SEPIA -> cm.set(
                floatArrayOf(
                    0.393f, 0.769f, 0.189f, 0f, 0f,
                    0.349f, 0.686f, 0.168f, 0f, 0f,
                    0.272f, 0.534f, 0.131f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            ImageFxFilter.HIGH_CONTRAST -> cm.set(
                floatArrayOf(
                    1.35f, 0f, 0f, 0f, -35f,
                    0f, 1.35f, 0f, 0f, -35f,
                    0f, 0f, 1.35f, 0f, -35f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            ImageFxFilter.WARM -> cm.set(
                floatArrayOf(
                    1.14f, 0f, 0f, 0f, 10f,
                    0f, 1.04f, 0f, 0f, 0f,
                    0f, 0f, 0.88f, 0f, -8f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            ImageFxFilter.COOL -> cm.set(
                floatArrayOf(
                    0.90f, 0f, 0f, 0f, -6f,
                    0f, 1.03f, 0f, 0f, 0f,
                    0f, 0f, 1.18f, 0f, 14f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            ImageFxFilter.INVERT -> cm.set(
                floatArrayOf(
                    -1f, 0f, 0f, 0f, 255f,
                    0f, -1f, 0f, 0f, 255f,
                    0f, 0f, -1f, 0f, 255f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        }
        if (fx != ImageFxFilter.NONE) p.colorFilter = ColorMatrixColorFilter(cm)
        c.drawBitmap(scaled, 0f, 0f, p)
        if (scaled !== src) scaled.recycle()

        if (stampText.isNotBlank()) {
            val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.WHITE
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textSize = (min(out.width, out.height) * 0.065f).coerceIn(22f, 96f)
                setShadowLayer(6f, 2f, 2f, AndroidColor.BLACK)
            }
            c.drawText(stampText.trim(), out.width * 0.5f, out.height * 0.90f, tp)
        }
        return out
    }

    private fun writeBmp24(bmp: Bitmap, dest: File): Boolean {
        val w = bmp.width; val h = bmp.height
        val rowPad = (4 - (w * 3) % 4) % 4
        val imgSize = (w * 3 + rowPad) * h
        val fileSize = 54 + imgSize
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        FileOutputStream(dest).use { out ->
            val hdr = ByteArray(54)
            hdr[0] = 'B'.code.toByte(); hdr[1] = 'M'.code.toByte()
            fun put32(o: Int, v: Int) { hdr[o] = (v and 0xFF).toByte(); hdr[o+1] = ((v ushr 8) and 0xFF).toByte(); hdr[o+2] = ((v ushr 16) and 0xFF).toByte(); hdr[o+3] = ((v ushr 24) and 0xFF).toByte() }
            put32(2, fileSize); put32(10, 54); put32(14, 40); put32(18, w); put32(22, h)
            hdr[26] = 1; hdr[28] = 24; put32(34, imgSize)
            out.write(hdr)
            val row = ByteArray(w * 3 + rowPad)
            for (y in h - 1 downTo 0) {
                var off = 0
                for (x in 0 until w) {
                    val px = pixels[y * w + x]
                    row[off++] = (px and 0xFF).toByte()
                    row[off++] = ((px ushr 8) and 0xFF).toByte()
                    row[off++] = ((px ushr 16) and 0xFF).toByte()
                }
                out.write(row)
            }
        }
        return dest.exists() && dest.length() > 54L
    }

    fun runImagesToPdf(ctrl: SonifyMediaConverterController, imageUris: List<Uri>, pdfTitle: String) {
        if (imageUris.isEmpty()) { ctrl.showToolBanner("בחר לפחות תמונה אחת ליצירת PDF"); return }
        val outName = "${ctrl.cleanFileName(pdfTitle.ifBlank { "Sonify_Document" })}.pdf"
        ctrl.launchProToolTask(outName, totalSteps = imageUris.size) {
            val pdfDoc = PdfDocument()
            val outFile = File(ctrl.tempWorkDir, "out_${System.currentTimeMillis()}.pdf")
            var pageCount = 0
            try {
                imageUris.forEachIndexed { idx, uri ->
                    if (ctrl.isCancelledNow()) return@forEachIndexed
                    val bmp = runCatching { ctrl.appContext.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } }.getOrNull()
                    if (bmp != null) {
                        val maxSide = 1600
                        val scaled = if (max(bmp.width, bmp.height) > maxSide) {
                            val s = maxSide.toFloat() / max(bmp.width, bmp.height).toFloat()
                            Bitmap.createScaledBitmap(bmp, (bmp.width * s).roundToInt().coerceAtLeast(100), (bmp.height * s).roundToInt().coerceAtLeast(100), true)
                                .also { if (it !== bmp) bmp.recycle() }
                        } else bmp
                        val pageInfo = PdfDocument.PageInfo.Builder(scaled.width, scaled.height, pageCount + 1).create()
                        val page = pdfDoc.startPage(pageInfo)
                        page.canvas.drawBitmap(scaled, 0f, 0f, null)
                        pdfDoc.finishPage(page)
                        scaled.recycle()
                        pageCount++
                    }
                    ctrl.reportToolProgress(idx, imageUris.size, outName, 1f)
                }
                if (pageCount == 0) return@launchProToolTask Pair(false, "לא ניתן לקרוא את התמונות")
                FileOutputStream(outFile).use { pdfDoc.writeTo(it) }
                // Export PDF via Download/Documents fallback or SAF
                val saved = ctrl.exportToolFile(outFile, outName, "application/pdf", false, false, "PDF ($pageCount עמ')")
                Pair(saved != null, if (saved != null) "PDF נוצר ($pageCount עמודים): ${saved.savedLocation}" else "שגיאה בשמירת ה-PDF")
            } finally {
                runCatching { pdfDoc.close() }
                outFile.delete()
            }
        }
    }

    fun runPdfToImages(ctrl: SonifyMediaConverterController, pdfUri: Uri, asPng: Boolean) {
        val base = ctrl.cleanFileName(queryDisplayName(ctrl.appContext, pdfUri).substringBeforeLast(".").ifBlank { "PDF_Page" })
        val ext = if (asPng) "png" else "jpg"
        val mime = if (asPng) "image/png" else "image/jpeg"
        ctrl.launchProToolTask("ממיר PDF לתמונות...") {
            val localPdf = ctrl.copyToolUri(pdfUri, "in_pdf_${System.currentTimeMillis()}.pdf")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת קובץ ה-PDF")
            var pfd: ParcelFileDescriptor? = null
            var renderer: PdfRenderer? = null
            var okCount = 0
            try {
                pfd = ParcelFileDescriptor.open(localPdf, ParcelFileDescriptor.MODE_READ_ONLY)
                renderer = PdfRenderer(pfd)
                val pages = renderer.pageCount.coerceAtMost(30)
                if (pages <= 0) return@launchProToolTask Pair(false, "קובץ PDF ריק")
                for (i in 0 until pages) {
                    if (ctrl.isCancelledNow()) break
                    val page = renderer.openPage(i)
                    val scale = 2
                    val w = (page.width * scale).coerceIn(400, 2200)
                    val h = (page.height * scale).coerceIn(400, 3000)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    val c = Canvas(bmp)
                    c.drawColor(AndroidColor.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    page.close()

                    val outF = File(ctrl.tempWorkDir, "pdf_p${i}_${System.currentTimeMillis()}.$ext")
                    FileOutputStream(outF).use {
                        bmp.compress(if (asPng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 92, it)
                    }
                    bmp.recycle()
                    val pageName = "${base}_Page${i + 1}.$ext"
                    val saved = ctrl.exportToolFile(outF, pageName, mime, false, true, "PDF->${ext.uppercase()}")
                    if (saved != null) okCount++
                    outF.delete()
                    ctrl.reportToolProgress(i, pages, pageName, 1f)
                }
                Pair(okCount > 0, "הומרו ונשמרו $okCount עמודי PDF כתמונות HD!")
            } finally {
                runCatching { renderer?.close() }
                runCatching { pfd?.close() }
                localPdf.delete()
            }
        }
    }

    fun runPhotoCollage(ctrl: SonifyMediaConverterController, imageUris: List<Uri>, layoutMode: String) {
        val picked = imageUris.take(4)
        if (picked.size < 2) { ctrl.showToolBanner("בחר 2 עד 4 תמונות ליצירת קולאז'"); return }
        val outName = "Sonify_Collage_${System.currentTimeMillis() % 100000}.jpg"
        ctrl.launchProToolTask(outName) {
            val bmps = picked.mapNotNull { u ->
                runCatching { ctrl.appContext.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it) } }.getOrNull()
            }
            if (bmps.size < 2) return@launchProToolTask Pair(false, "שגיאה בטעינת התמונות")
            val canvasW = 1440
            val canvasH = if (layoutMode == "VERTICAL") 1920 else 1440
            val gap = 14f
            val outBmp = Bitmap.createBitmap(canvasW, canvasH, Bitmap.Config.ARGB_8888)
            val c = Canvas(outBmp)
            c.drawColor(AndroidColor.rgb(12, 16, 26))
            val rects: List<RectF> = when {
                bmps.size == 2 && layoutMode == "VERTICAL" -> listOf(
                    RectF(gap, gap, canvasW - gap, canvasH * 0.5f - gap * 0.5f),
                    RectF(gap, canvasH * 0.5f + gap * 0.5f, canvasW - gap, canvasH - gap)
                )
                bmps.size == 2 -> listOf(
                    RectF(gap, gap, canvasW * 0.5f - gap * 0.5f, canvasH - gap),
                    RectF(canvasW * 0.5f + gap * 0.5f, gap, canvasW - gap, canvasH - gap)
                )
                bmps.size == 3 -> listOf(
                    RectF(gap, gap, canvasW - gap, canvasH * 0.5f - gap * 0.5f),
                    RectF(gap, canvasH * 0.5f + gap * 0.5f, canvasW * 0.5f - gap * 0.5f, canvasH - gap),
                    RectF(canvasW * 0.5f + gap * 0.5f, canvasH * 0.5f + gap * 0.5f, canvasW - gap, canvasH - gap)
                )
                else -> listOf(
                    RectF(gap, gap, canvasW * 0.5f - gap * 0.5f, canvasH * 0.5f - gap * 0.5f),
                    RectF(canvasW * 0.5f + gap * 0.5f, gap, canvasW - gap, canvasH * 0.5f - gap * 0.5f),
                    RectF(gap, canvasH * 0.5f + gap * 0.5f, canvasW * 0.5f - gap * 0.5f, canvasH - gap),
                    RectF(canvasW * 0.5f + gap * 0.5f, canvasH * 0.5f + gap * 0.5f, canvasW - gap, canvasH - gap)
                )
            }
            bmps.forEachIndexed { idx, b ->
                val dst = rects.getOrNull(idx) ?: return@forEachIndexed
                val srcRatio = b.width.toFloat() / b.height.coerceAtLeast(1)
                val dstRatio = dst.width() / dst.height().coerceAtLeast(1f)
                val crop = if (srcRatio > dstRatio) {
                    val nw = (b.height * dstRatio).toInt()
                    Rect((b.width - nw) / 2, 0, (b.width + nw) / 2, b.height)
                } else {
                    val nh = (b.width / dstRatio).toInt()
                    Rect(0, (b.height - nh) / 2, b.width, (b.height + nh) / 2)
                }
                c.drawBitmap(b, crop, dst, Paint(Paint.FILTER_BITMAP_FLAG))
                b.recycle()
            }
            val outF = File(ctrl.tempWorkDir, "col_${System.currentTimeMillis()}.jpg")
            try {
                FileOutputStream(outF).use { outBmp.compress(Bitmap.CompressFormat.JPEG, 93, it) }
                outBmp.recycle()
                val saved = ctrl.exportToolFile(outF, outName, "image/jpeg", false, true, "COLLAGE")
                Pair(saved != null, if (saved != null) "קולאז' נשמר בגלריה!" else "שגיאה בשמירה")
            } finally {
                outF.delete()
            }
        }
    }

    fun extractImageColorPalette(context: Context, imageUri: Uri): List<Pair<Int, String>> {
        val bmp = runCatching { context.contentResolver.openInputStream(imageUri)?.use { BitmapFactory.decodeStream(it) } }.getOrNull()
            ?: return emptyList()
        return try {
            val scaled = Bitmap.createScaledBitmap(bmp, 160, 160, true)
            val pal = Palette.from(scaled).maximumColorCount(12).generate()
            if (scaled !== bmp) scaled.recycle()
            val swatches = pal.swatches.sortedByDescending { it.population }.take(6)
            swatches.map { sw ->
                val rgb = sw.rgb
                val hex = String.format("#%06X", 0xFFFFFF and rgb)
                rgb to hex
            }
        } finally {
            bmp.recycle()
        }
    }

    // ---------------------------------------------------------------------
    // ד. רשתות חברתיות וכלים מיוחדים (Sticker, Privacy Strip, Inspector, Multi-Format Bundle)
    // ---------------------------------------------------------------------
    fun runAnimatedStickerMaker(ctrl: SonifyMediaConverterController, item: ConverterInputFile, asWebp: Boolean) {
        val ext = if (asWebp) "webp" else "gif"
        val mime = if (asWebp) "image/webp" else "image/gif"
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        val outName = "${base}_STICKER.$ext"
        ctrl.launchProToolTask(outName) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val inFile = ctrl.copyToolUri(item.uri, "st_in_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת הקובץ")
            val outFile = File(ctrl.tempWorkDir, "st_out_${System.currentTimeMillis()}.$ext")
            try {
                val vf = "fps=12,scale=512:512:force_original_aspect_ratio=increase,crop=512:512"
                val args = if (asWebp) {
                    listOf("-y", "-t", "6", "-i", inFile.absolutePath, "-vf", vf, "-vcodec", "libwebp", "-lossless", "0", "-q:v", "65", "-loop", "0", "-an", outFile.absolutePath)
                } else {
                    listOf("-y", "-t", "6", "-i", inFile.absolutePath, "-vf", vf, "-an", outFile.absolutePath)
                }
                var (ok, err) = runFfmpeg(ctrl, args, min(item.durationMs, 6000L), 0, 1, outName)
                if (!ok && asWebp && !ctrl.isCancelledNow()) {
                    // Fallback to animated GIF if libwebp isn't enabled
                    val gifOut = File(ctrl.tempWorkDir, "st_fb_${System.currentTimeMillis()}.gif")
                    val fb = runFfmpeg(ctrl, listOf("-y", "-t", "6", "-i", inFile.absolutePath, "-vf", vf, "-an", gifOut.absolutePath), 6000L, 0, 1, outName)
                    if (fb.first && gifOut.exists()) {
                        val saved = ctrl.exportToolFile(gifOut, "${base}_STICKER.gif", "image/gif", false, true, "STICKER GIF")
                        gifOut.delete()
                        return@launchProToolTask Pair(saved != null, if (saved != null) "סטיקר נשמר: ${saved.savedLocation}" else "שגיאה בשמירה")
                    }
                    gifOut.delete()
                }
                if (ok && outFile.exists() && outFile.length() > 512L) {
                    val saved = ctrl.exportToolFile(outFile, outName, mime, false, true, "STICKER ${ext.uppercase()}")
                    Pair(saved != null, if (saved != null) "סטיקר 512px נשמר: ${saved.savedLocation}" else "שגיאה בשמירה")
                } else Pair(false, err)
            } finally {
                inFile.delete(); outFile.delete()
            }
        }
    }

    fun runPrivacyMetadataStripper(ctrl: SonifyMediaConverterController, item: ConverterInputFile) {
        val ext = ctrl.cleanFileExt(item.displayName).ifBlank { if (item.isVideo) "mp4" else "mp3" }
        val mime = if (item.isVideo) "video/mp4" else if (item.mimeType.startsWith("image/")) "image/jpeg" else "audio/mpeg"
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        val outName = "${base}_CLEAN.$ext"
        ctrl.launchProToolTask(outName) {
            if (item.mimeType.startsWith("image/")) {
                // Re-compressing bitmap strips 100% of EXIF, GPS, camera serial & location data!
                val bmp = runCatching { ctrl.appContext.contentResolver.openInputStream(item.uri)?.use { BitmapFactory.decodeStream(it) } }.getOrNull()
                    ?: return@launchProToolTask Pair(false, "שגיאה בקריאת התמונה")
                val outF = File(ctrl.tempWorkDir, "clean_${System.currentTimeMillis()}.jpg")
                FileOutputStream(outF).use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
                bmp.recycle()
                val saved = ctrl.exportToolFile(outF, "${base}_CLEAN.jpg", "image/jpeg", false, true, "CLEAN JPG")
                outF.delete()
                return@launchProToolTask Pair(saved != null, if (saved != null) "כל נתוני GPS ו-EXIF נוקו ונשמרו!" else "שגיאה בשמירה")
            }
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val inFile = ctrl.copyToolUri(item.uri, "cl_in_${System.currentTimeMillis()}.$ext")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת הקובץ")
            val outFile = File(ctrl.tempWorkDir, "cl_out_${System.currentTimeMillis()}.$ext")
            try {
                val args = listOf("-y", "-i", inFile.absolutePath, "-map_metadata", "-1", "-c", "copy", outFile.absolutePath)
                val (ok, err) = runFfmpeg(ctrl, args, item.durationMs, 0, 1, outName)
                if (ok && outFile.exists() && outFile.length() > 256L) {
                    val saved = ctrl.exportToolFile(outFile, outName, mime, item.isVideo, false, "CLEAN ${ext.uppercase()}")
                    Pair(saved != null, if (saved != null) "כל המטא-דאטה וה-GPS הוסרו בהצלחה!" else "שגיאה בשמירה")
                } else Pair(false, err)
            } finally {
                inFile.delete(); outFile.delete()
            }
        }
    }

    fun runMultiFormatBundle(ctrl: SonifyMediaConverterController, item: ConverterInputFile, bundleType: String) {
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        val audioBundle = (bundleType == "AUDIO_TRIO")
        ctrl.launchProToolTask("מייצא חבילת 3 פורמטים...", totalSteps = 3) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val inFile = ctrl.copyToolUri(item.uri, "mb_in_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת הקובץ")
            var okCount = 0
            try {
                if (audioBundle) {
                    val targets = listOf(ConverterAudioFormat.MP3, ConverterAudioFormat.M4A, ConverterAudioFormat.WAV)
                    targets.forEachIndexed { i, fmt ->
                        if (ctrl.isCancelledNow()) return@forEachIndexed
                        val outF = File(ctrl.tempWorkDir, "mb_${i}_${System.currentTimeMillis()}.${fmt.ext}")
                        val enc = ConverterFfmpegRuntime.pickBestEncoder(fmt.preferredEncoders, "aac")
                        val args = mutableListOf("-y", "-i", inFile.absolutePath, "-vn", "-map", "0:a:0", "-map_metadata", "0", "-c:a", enc)
                        if (!fmt.isLossless) args.addAll(listOf("-b:a", "256k"))
                        args.add(outF.absolutePath)
                        val name = "${base}_${fmt.label}.${fmt.ext}"
                        val (ok, _) = runFfmpeg(ctrl, args, item.durationMs, i, 3, name)
                        if (ok && outF.exists()) {
                            if (ctrl.exportToolFile(outF, name, fmt.mime, false, false, fmt.label) != null) okCount++
                        }
                        outF.delete()
                    }
                } else {
                    // Video Pack: MP4 + MP3 Audio Extract + Animated GIF Preview!
                    val mp4F = File(ctrl.tempWorkDir, "mb_v_${System.currentTimeMillis()}.mp4")
                    val mp3F = File(ctrl.tempWorkDir, "mb_a_${System.currentTimeMillis()}.mp3")
                    val gifF = File(ctrl.tempWorkDir, "mb_g_${System.currentTimeMillis()}.gif")
                    val vEnc = ConverterFfmpegRuntime.pickBestEncoder(ConverterVideoFormat.MP4.preferredVideoEncoders, "mpeg4")
                    val mp4Args = mutableListOf("-y", "-i", inFile.absolutePath, "-vf", "scale=trunc(iw/2)*2:trunc(ih/2)*2")
                    ctrl.appendVideoEnc(mp4Args, vEnc, ConverterVideoQuality.BALANCED, 0, ConverterVideoFormat.MP4)
                    mp4Args.addAll(listOf("-pix_fmt", "yuv420p", "-c:a", "aac", "-movflags", "+faststart", mp4F.absolutePath))
                    if (runFfmpeg(ctrl, mp4Args, item.durationMs, 0, 3, "${base}_PACK.mp4").first && mp4F.exists()) {
                        if (ctrl.exportToolFile(mp4F, "${base}_PACK.mp4", "video/mp4", true, false, "MP4") != null) okCount++
                    }
                    val mp3Enc = ConverterFfmpegRuntime.pickBestEncoder(listOf("libmp3lame"), "aac")
                    if (runFfmpeg(ctrl, listOf("-y", "-i", inFile.absolutePath, "-vn", "-c:a", mp3Enc, "-b:a", "256k", mp3F.absolutePath), item.durationMs, 1, 3, "${base}_PACK.mp3").first && mp3F.exists()) {
                        if (ctrl.exportToolFile(mp3F, "${base}_PACK.mp3", "audio/mpeg", false, false, "MP3") != null) okCount++
                    }
                    if (runFfmpeg(ctrl, listOf("-y", "-t", "6", "-i", inFile.absolutePath, "-vf", "fps=10,scale=420:-1:flags=lanczos", gifF.absolutePath), 6000L, 2, 3, "${base}_PACK.gif").first && gifF.exists()) {
                        if (ctrl.exportToolFile(gifF, "${base}_PACK.gif", "image/gif", false, true, "GIF") != null) okCount++
                    }
                    mp4F.delete(); mp3F.delete(); gifF.delete()
                }
                Pair(okCount > 0, "נוצרו ונשמרו $okCount מתוך 3 קבצים בחבילה!")
            } finally {
                inFile.delete()
            }
        }
    }

    fun inspectMediaDeep(context: Context, item: ConverterInputFile): MediaInspectorReport {
        var vCodec = ""; var aCodec = ""; var fpsStr = ""; var sr = 0; var ch = 0
        val ext = MediaExtractor()
        try {
            ext.setDataSource(context, item.uri, null)
            for (i in 0 until ext.trackCount) {
                val f = ext.getTrackFormat(i)
                val m = f.getString(MediaFormat.KEY_MIME).orEmpty()
                if (m.startsWith("video/") && vCodec.isBlank()) {
                    vCodec = m.substringAfter("video/").uppercase()
                    if (f.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                        fpsStr = "${f.getInteger(MediaFormat.KEY_FRAME_RATE)} fps"
                    }
                } else if (m.startsWith("audio/") && aCodec.isBlank()) {
                    aCodec = m.substringAfter("audio/").uppercase()
                    if (f.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sr = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    if (f.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) ch = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                }
            }
        } catch (_: Exception) {
            // fallback to metadata
        } finally {
            runCatching { ext.release() }
        }
        return MediaInspectorReport(
            fileName = item.displayName,
            fileSizeBytes = item.sizeBytes,
            durationMs = item.durationMs,
            mimeType = item.mimeType,
            isVideo = item.isVideo,
            width = item.width,
            height = item.height,
            videoCodec = vCodec.ifBlank { if (item.isVideo) "VIDEO" else "—" },
            videoFps = fpsStr.ifBlank { "—" },
            audioCodec = aCodec.ifBlank { "AUDIO" },
            sampleRateHz = sr,
            channels = ch,
            bitrateKbps = item.bitrateKbps,
            title = item.detectedTitle,
            artist = item.detectedArtist,
            album = item.detectedAlbum,
            hasCoverArt = item.hasEmbeddedCover
        )
    }

    // ---------------------------------------------------------------------
    // ה. 36 כלי האולפן החדשים (Audio Pro, Video Pro, Image Cutout & PDF, Android 17 & Creators)
    // ---------------------------------------------------------------------

    fun runAudioCrossfadeDjMix(
        ctrl: SonifyMediaConverterController,
        items: List<ConverterInputFile>,
        crossfadeSec: Float,
        targetFormat: ConverterAudioFormat
    ) {
        if (items.size < 2) {
            ctrl.showToolBanner("בחר לפחות 2 קבצי אודיו בתור למיזוג DJ")
            return
        }
        val cf = crossfadeSec.coerceIn(1f, 10f)
        val outName = "Sonify_DJ_Mix_${items.size}tracks.${targetFormat.ext}"
        ctrl.launchProToolTask(outName) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val temps = mutableListOf<File>()
            val outFile = File(ctrl.tempWorkDir, "dj_mix_${System.currentTimeMillis()}.${targetFormat.ext}")
            try {
                items.take(12).forEachIndexed { i, itm ->
                    ctrl.copyToolUri(itm.uri, "dj_in_${i}_${System.currentTimeMillis()}.${ctrl.cleanFileExt(itm.displayName)}")?.let { temps.add(it) }
                }
                if (temps.size < 2) return@launchProToolTask Pair(false, "שגיאה בקריאת הקבצים למיזוג")
                val args = mutableListOf("-y")
                temps.forEach { args.addAll(listOf("-i", it.absolutePath)) }
                val cfStr = String.format(Locale.US, "%.2f", cf)
                val fc = buildString {
                    temps.indices.forEach { i -> append("[$i:a]aformat=sample_rates=44100:channel_layouts=stereo[a$i];") }
                    var cur = "[a0]"
                    for (i in 1 until temps.size) {
                        val next = if (i == temps.lastIndex) "[outa]" else "[m$i]"
                        append("${cur}[a$i]acrossfade=d=$cfStr:c1=tri:c2=tri$next;")
                        cur = next
                    }
                }.trimEnd(';')
                val enc = ConverterFfmpegRuntime.pickBestEncoder(targetFormat.preferredEncoders, "aac")
                args.addAll(listOf("-filter_complex", fc, "-map", "[outa]", "-c:a", enc))
                if (!targetFormat.isLossless) args.addAll(listOf("-b:a", "256k"))
                if (targetFormat == ConverterAudioFormat.MP3) args.addAll(listOf("-id3v2_version", "3", "-write_id3v1", "1"))
                args.add(outFile.absolutePath)
                val expectedMs = (items.sumOf { it.durationMs.coerceAtLeast(4000L) } - (cf * 1000f * (temps.size - 1)).toLong()).coerceAtLeast(3000L)
                val (ok, err) = runFfmpeg(ctrl, args, expectedMs, 0, 1, outName)
                if (ok && outFile.exists() && outFile.length() > 512L) {
                    val saved = ctrl.exportToolFile(outFile, outName, targetFormat.mime, false, false, "DJ ${targetFormat.label}")
                    Pair(saved != null, if (saved != null) "מיקס DJ נשמר: ${saved.savedLocation}" else "שגיאה בשמירה")
                } else Pair(false, err)
            } finally {
                temps.forEach { it.delete() }; outFile.delete()
            }
        }
    }

    fun runAudioRingtoneStudio(
        ctrl: SonifyMediaConverterController,
        item: ConverterInputFile,
        lengthSec: Float,
        autoFindPeak: Boolean,
        customStartSec: Float,
        asM4r: Boolean
    ) {
        val fmt = if (asM4r) ConverterAudioFormat.M4R else ConverterAudioFormat.MP3
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        val outName = "${base}_RINGTONE.${fmt.ext}"
        ctrl.launchProToolTask(outName) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val inFile = ctrl.copyToolUri(item.uri, "ring_in_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת הקובץ")
            val outFile = File(ctrl.tempWorkDir, "ring_out_${System.currentTimeMillis()}.${fmt.ext}")
            try {
                val totalSec = (item.durationMs / 1000f).coerceAtLeast(5f)
                val targetLen = lengthSec.coerceIn(5f, min(if (asM4r) 39.5f else 45f, totalSec))
                val stSec = if (autoFindPeak) {
                    val peaks = MediaTimelineExtractor.extractWaveformPeaks(ctrl.appContext, item.uri, item.durationMs, 110)
                    MediaTimelineExtractor.findBestPeakWindow(peaks, totalSec, targetLen).first
                } else {
                    customStartSec.coerceIn(0f, (totalSec - targetLen).coerceAtLeast(0f))
                }
                val fadeOutSt = (targetLen - 2.0f).coerceAtLeast(0.5f)
                val af = "loudnorm=I=-14:TP=-1.5:LRA=11,afade=t=in:st=0:d=1.0,afade=t=out:st=${String.format(Locale.US, "%.2f", fadeOutSt)}:d=2.0"
                val enc = ConverterFfmpegRuntime.pickBestEncoder(fmt.preferredEncoders, "aac")
                val args = mutableListOf(
                    "-y",
                    "-ss", String.format(Locale.US, "%.2f", stSec),
                    "-i", inFile.absolutePath,
                    "-t", String.format(Locale.US, "%.2f", targetLen),
                    "-vn", "-map", "0:a:0", "-af", af, "-c:a", enc, "-b:a", "256k"
                )
                if (fmt == ConverterAudioFormat.MP3) args.addAll(listOf("-id3v2_version", "3", "-write_id3v1", "1"))
                if (fmt == ConverterAudioFormat.M4R) args.addAll(listOf("-f", "ipod"))
                args.add(outFile.absolutePath)
                val (ok, err) = runFfmpeg(ctrl, args, (targetLen * 1000f).toLong(), 0, 1, outName)
                if (ok && outFile.exists() && outFile.length() > 512L) {
                    val saved = ctrl.exportToolFile(outFile, outName, fmt.mime, false, false, "RING ${fmt.label}")
                    Pair(saved != null, if (saved != null) "רינגטון נשמר: ${saved.savedLocation}" else "שגיאה בשמירה")
                } else Pair(false, err)
            } finally {
                inFile.delete(); outFile.delete()
            }
        }
    }

    fun runAudioWaveformVideoPro(
        ctrl: SonifyMediaConverterController,
        item: ConverterInputFile,
        visualStyle: String, // "WAVE", "SPECTRUM", "BARS"
        ratio: ConverterAspectRatio,
        accentHex: String
    ) {
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        val outName = "${base}_${visualStyle}.mp4"
        ctrl.launchProToolTask(outName) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val inFile = ctrl.copyToolUri(item.uri, "wv_in_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת הקובץ")
            val outFile = File(ctrl.tempWorkDir, "wv_out_${System.currentTimeMillis()}.mp4")
            try {
                val tw = if (ratio.w > 0) ratio.w else 1280
                val th = if (ratio.h > 0) ratio.h else 720
                val col = accentHex.ifBlank { "0x00E5FF" }
                val waveExpr = when (visualStyle) {
                    "SPECTRUM" -> "[0:a]showfreqs=s=${tw}x${th / 2}:mode=bar:fscale=log:ascale=sqrt:colors=$col[vis]"
                    "BARS" -> "[0:a]showcqt=s=${tw}x${th / 2}:count=4:csp=bt709[vis]"
                    else -> "[0:a]showwaves=s=${tw}x${th / 2}:mode=cline:rate=25:colors=$col[vis]"
                }
                val fc = "color=c=#080D18:s=${tw}x${th}:r=25[bg];$waveExpr;[bg][vis]overlay=0:(H-h)/2:shortest=1[outv]"
                val vEnc = ConverterFfmpegRuntime.pickBestEncoder(ConverterVideoFormat.MP4.preferredVideoEncoders, "mpeg4")
                val args = mutableListOf("-y", "-i", inFile.absolutePath, "-filter_complex", fc, "-map", "[outv]", "-map", "0:a:0")
                ctrl.appendVideoEnc(args, vEnc, ConverterVideoQuality.HIGH, 0, ConverterVideoFormat.MP4)
                args.addAll(listOf("-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a", "192k", "-shortest", "-movflags", "+faststart", outFile.absolutePath))
                var (ok, err) = runFfmpeg(ctrl, args, item.durationMs, 0, 1, outName)
                if (!ok && visualStyle == "BARS" && !ctrl.isCancelledNow()) {
                    val fbFc = "color=c=#080D18:s=${tw}x${th}:r=25[bg];[0:a]showwaves=s=${tw}x${th / 2}:mode=line:rate=25:colors=$col[vis];[bg][vis]overlay=0:(H-h)/2:shortest=1[outv]"
                    val fbArgs = mutableListOf("-y", "-i", inFile.absolutePath, "-filter_complex", fbFc, "-map", "[outv]", "-map", "0:a:0")
                    ctrl.appendVideoEnc(fbArgs, vEnc, ConverterVideoQuality.HIGH, 0, ConverterVideoFormat.MP4)
                    fbArgs.addAll(listOf("-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a", "192k", "-shortest", "-movflags", "+faststart", outFile.absolutePath))
                    val retry = runFfmpeg(ctrl, fbArgs, item.durationMs, 0, 1, outName)
                    ok = retry.first; err = retry.second
                }
                if (ok && outFile.exists() && outFile.length() > 1024L) {
                    val saved = ctrl.exportToolFile(outFile, outName, "video/mp4", true, false, "WAVE MP4")
                    Pair(saved != null, if (saved != null) "נשמר: ${saved.savedLocation}" else "שגיאה בשמירה")
                } else Pair(false, err)
            } finally {
                inFile.delete(); outFile.delete()
            }
        }
    }

    fun runVideoKenBurnsMotion(
        ctrl: SonifyMediaConverterController,
        photoUri: Uri,
        bgAudioUri: Uri?,
        motionMode: String, // "ZOOM_IN", "ZOOM_OUT", "PAN_RIGHT"
        durationSec: Float,
        ratio: ConverterAspectRatio
    ) {
        val outName = "Sonify_KenBurns_${motionMode}.mp4"
        ctrl.launchProToolTask(outName) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val imgFile = File(ctrl.tempWorkDir, "kb_img_${System.currentTimeMillis()}.jpg")
            val audioFile = bgAudioUri?.let { ctrl.copyToolUri(it, "kb_aud_${System.currentTimeMillis()}.bin") }
            val outFile = File(ctrl.tempWorkDir, "kb_out_${System.currentTimeMillis()}.mp4")
            try {
                val tw = if (ratio.w > 0) ratio.w else 1280
                val th = if (ratio.h > 0) ratio.h else 720
                val rawBmp = ctrl.appContext.contentResolver.openInputStream(photoUri)?.use { BitmapFactory.decodeStream(it) }
                    ?: return@launchProToolTask Pair(false, "שגיאה בטעינת התמונה")
                val scaled = Bitmap.createScaledBitmap(rawBmp, (tw * 1.4f).toInt(), (th * 1.4f).toInt(), true)
                if (scaled !== rawBmp) rawBmp.recycle()
                FileOutputStream(imgFile).use { scaled.compress(Bitmap.CompressFormat.JPEG, 94, it) }
                scaled.recycle()

                val fps = 25
                val frames = (durationSec.coerceIn(3f, 20f) * fps).roundToInt()
                val zp = when (motionMode) {
                    "ZOOM_OUT" -> "zoompan=z='max(1.0,1.30-0.0012*on)':x='iw/2-(iw/zoom/2)':y='ih/2-(ih/zoom/2)':d=$frames:s=${tw}x${th}:fps=$fps"
                    "PAN_RIGHT" -> "zoompan=z='1.18':x='min(iw-iw/zoom,on*2)':y='ih/2-(ih/zoom/2)':d=$frames:s=${tw}x${th}:fps=$fps"
                    else -> "zoompan=z='min(1.32,zoom+0.0014)':x='iw/2-(iw/zoom/2)':y='ih/2-(ih/zoom/2)':d=$frames:s=${tw}x${th}:fps=$fps"
                }
                val args = mutableListOf("-y", "-loop", "1", "-i", imgFile.absolutePath)
                if (audioFile != null) args.addAll(listOf("-i", audioFile.absolutePath))
                args.addAll(listOf("-vf", zp, "-t", String.format(Locale.US, "%.1f", durationSec.coerceIn(3f, 20f))))
                val vEnc = ConverterFfmpegRuntime.pickBestEncoder(ConverterVideoFormat.MP4.preferredVideoEncoders, "mpeg4")
                ctrl.appendVideoEnc(args, vEnc, ConverterVideoQuality.HIGH, 0, ConverterVideoFormat.MP4)
                args.addAll(listOf("-pix_fmt", "yuv420p"))
                if (audioFile != null) args.addAll(listOf("-map", "0:v:0", "-map", "1:a:0", "-c:a", "aac", "-b:a", "192k", "-shortest"))
                else args.add("-an")
                args.addAll(listOf("-movflags", "+faststart", outFile.absolutePath))
                val (ok, err) = runFfmpeg(ctrl, args, (durationSec * 1000f).toLong(), 0, 1, outName)
                if (ok && outFile.exists() && outFile.length() > 1024L) {
                    val saved = ctrl.exportToolFile(outFile, outName, "video/mp4", true, false, "ZOOM MP4")
                    Pair(saved != null, if (saved != null) "נשמר: ${saved.savedLocation}" else "שגיאה בשמירה")
                } else Pair(false, err)
            } finally {
                imgFile.delete(); audioFile?.delete(); outFile.delete()
            }
        }
    }

    fun runVideoPrivacyBlur(
        ctrl: SonifyMediaConverterController,
        item: ConverterInputFile,
        regionMode: String, // "TOP", "CENTER", "BOTTOM", "FULL"
        pixelate: Boolean
    ) {
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        val outName = "${base}_PRIVACY.mp4"
        ctrl.launchProToolTask(outName) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val inFile = ctrl.copyToolUri(item.uri, "pv_in_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת הווידאו")
            val outFile = File(ctrl.tempWorkDir, "pv_out_${System.currentTimeMillis()}.mp4")
            try {
                val blurOp = if (pixelate) "scale=max(16\\,trunc(iw/14)):max(16\\,trunc(ih/14)):flags=neighbor,scale=iw*14:ih*14:flags=neighbor" else "boxblur=18:5"
                val hasAudio = MediaTimelineExtractor.fileHasAudioTrack(inFile)
                val args = mutableListOf("-y", "-i", inFile.absolutePath)
                if (regionMode == "FULL") {
                    args.addAll(listOf("-vf", "$blurOp,scale=trunc(iw/2)*2:trunc(ih/2)*2"))
                } else {
                    val cropY = when (regionMode) {
                        "TOP" -> "0"
                        "BOTTOM" -> "ih*0.64"
                        else -> "ih*0.30"
                    }
                    val overlayY = when (regionMode) {
                        "TOP" -> "0"
                        "BOTTOM" -> "H*0.64"
                        else -> "H*0.30"
                    }
                    val fc = "[0:v]scale=trunc(iw/2)*2:trunc(ih/2)*2,split[base][reg];[reg]crop=iw:ih*0.36:0:$cropY,$blurOp[bl];[base][bl]overlay=0:$overlayY[outv]"
                    args.addAll(listOf("-filter_complex", fc, "-map", "[outv]"))
                    if (hasAudio) args.addAll(listOf("-map", "0:a:0"))
                }
                val vEnc = ConverterFfmpegRuntime.pickBestEncoder(ConverterVideoFormat.MP4.preferredVideoEncoders, "mpeg4")
                ctrl.appendVideoEnc(args, vEnc, ConverterVideoQuality.HIGH, 0, ConverterVideoFormat.MP4)
                args.addAll(listOf("-pix_fmt", "yuv420p"))
                if (hasAudio) args.addAll(listOf("-c:a", "copy")) else args.add("-an")
                args.addAll(listOf("-movflags", "+faststart", outFile.absolutePath))
                val (ok, err) = runFfmpeg(ctrl, args, item.durationMs, 0, 1, outName)
                if (ok && outFile.exists() && outFile.length() > 1024L) {
                    val saved = ctrl.exportToolFile(outFile, outName, "video/mp4", true, false, "BLUR MP4")
                    Pair(saved != null, if (saved != null) "נשמר: ${saved.savedLocation}" else "שגיאה בשמירה")
                } else Pair(false, err)
            } finally {
                inFile.delete(); outFile.delete()
            }
        }
    }

    fun runVideoRecHudOverlay(
        ctrl: SonifyMediaConverterController,
        item: ConverterInputFile,
        hudLabel: String,
        dateStamp: String
    ) {
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        val outName = "${base}_REC_HUD.mp4"
        ctrl.launchProToolTask(outName) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val inFile = ctrl.copyToolUri(item.uri, "hud_in_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת הווידאו")
            val hudPng = File(ctrl.tempWorkDir, "hud_${System.currentTimeMillis()}.png")
            val outFile = File(ctrl.tempWorkDir, "hud_out_${System.currentTimeMillis()}.mp4")
            try {
                val w = if (item.width in 320..1920) item.width else 1280
                val h = if (item.height in 320..1920) item.height else 720
                renderCamcorderHudPng(hudPng, w, h, hudLabel.ifBlank { "REC" }, dateStamp)
                val hasAudio = MediaTimelineExtractor.fileHasAudioTrack(inFile)
                val args = mutableListOf("-y", "-i", inFile.absolutePath, "-i", hudPng.absolutePath, "-filter_complex", "[0:v]scale=${w - (w % 2)}:${h - (h % 2)}[bv];[bv][1:v]overlay=0:0[outv]", "-map", "[outv]")
                if (hasAudio) args.addAll(listOf("-map", "0:a:0"))
                val vEnc = ConverterFfmpegRuntime.pickBestEncoder(ConverterVideoFormat.MP4.preferredVideoEncoders, "mpeg4")
                ctrl.appendVideoEnc(args, vEnc, ConverterVideoQuality.HIGH, 0, ConverterVideoFormat.MP4)
                args.addAll(listOf("-pix_fmt", "yuv420p"))
                if (hasAudio) args.addAll(listOf("-c:a", "copy")) else args.add("-an")
                args.addAll(listOf("-movflags", "+faststart", outFile.absolutePath))
                val (ok, err) = runFfmpeg(ctrl, args, item.durationMs, 0, 1, outName)
                if (ok && outFile.exists() && outFile.length() > 1024L) {
                    val saved = ctrl.exportToolFile(outFile, outName, "video/mp4", true, false, "REC MP4")
                    Pair(saved != null, if (saved != null) "נשמר: ${saved.savedLocation}" else "שגיאה בשמירה")
                } else Pair(false, err)
            } finally {
                inFile.delete(); hudPng.delete(); outFile.delete()
            }
        }
    }

    private fun renderCamcorderHudPng(dest: File, w: Int, h: Int, recLabel: String, dateStamp: String) {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val pad = min(w, h) * 0.055f
        val cornerLen = min(w, h) * 0.075f
        p.color = AndroidColor.argb(215, 255, 255, 255)
        p.style = Paint.Style.STROKE
        p.strokeWidth = (min(w, h) * 0.005f).coerceAtLeast(3f)
        // 4 viewfinder corner brackets
        c.drawLine(pad, pad, pad + cornerLen, pad, p); c.drawLine(pad, pad, pad, pad + cornerLen, p)
        c.drawLine(w - pad, pad, w - pad - cornerLen, pad, p); c.drawLine(w - pad, pad, w - pad, pad + cornerLen, p)
        c.drawLine(pad, h - pad, pad + cornerLen, h - pad, p); c.drawLine(pad, h - pad, pad, h - pad - cornerLen, p)
        c.drawLine(w - pad, h - pad, w - pad - cornerLen, h - pad, p); c.drawLine(w - pad, h - pad, w - pad, h - pad - cornerLen, p)
        // Red REC indicator top-left
        val fontSize = (min(w, h) * 0.042f).coerceIn(20f, 44f)
        p.style = Paint.Style.FILL
        p.color = AndroidColor.rgb(255, 45, 45)
        c.drawCircle(pad + fontSize * 0.65f, pad + fontSize * 1.15f, fontSize * 0.34f, p)
        p.color = AndroidColor.WHITE
        p.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        p.textSize = fontSize
        p.setShadowLayer(4f, 2f, 2f, AndroidColor.BLACK)
        c.drawText(recLabel.take(14), pad + fontSize * 1.3f, pad + fontSize * 1.42f, p)
        // Timestamp bottom-right
        val stamp = dateStamp.ifBlank { "HD • 60FPS • OMNIBEAT" }
        p.textAlign = Paint.Align.RIGHT
        p.textSize = fontSize * 0.78f
        c.drawText(stamp.take(28), w - pad - 12f, h - pad - 14f, p)
        FileOutputStream(dest).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
    }

    fun runVideoFreezeFrameMoment(
        ctrl: SonifyMediaConverterController,
        item: ConverterInputFile,
        freezeAtSec: Float,
        holdDurationSec: Float
    ) {
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        val outName = "${base}_FREEZE.mp4"
        ctrl.launchProToolTask(outName) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val inFile = ctrl.copyToolUri(item.uri, "frz_in_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת הווידאו")
            val outFile = File(ctrl.tempWorkDir, "frz_out_${System.currentTimeMillis()}.mp4")
            try {
                val totalSec = (item.durationMs / 1000f).coerceAtLeast(2f)
                val tFreeze = freezeAtSec.coerceIn(0.3f, (totalSec - 0.3f).coerceAtLeast(0.4f))
                val hold = holdDurationSec.coerceIn(1f, 8f)
                val tStr = String.format(Locale.US, "%.2f", tFreeze)
                val hStr = String.format(Locale.US, "%.2f", hold)
                val hasAudio = MediaTimelineExtractor.fileHasAudioTrack(inFile)

                val fc = if (hasAudio) {
                    "[0:v]trim=0:$tStr,setpts=PTS-STARTPTS,tpad=stop_mode=clone:stop_duration=$hStr[v1];" +
                        "[0:v]trim=$tStr,setpts=PTS-STARTPTS[v2];" +
                        "[0:a]atrim=0:$tStr,asetpts=PTS-STARTPTS,apad=pad_dur=$hStr[a1];" +
                        "[0:a]atrim=$tStr,asetpts=PTS-STARTPTS[a2];" +
                        "[v1][a1][v2][a2]concat=n=2:v=1:a=1[outv][outa]"
                } else {
                    "[0:v]trim=0:$tStr,setpts=PTS-STARTPTS,tpad=stop_mode=clone:stop_duration=$hStr[v1];" +
                        "[0:v]trim=$tStr,setpts=PTS-STARTPTS[v2];" +
                        "[v1][v2]concat=n=2:v=1:a=0[outv]"
                }
                val args = mutableListOf("-y", "-i", inFile.absolutePath, "-filter_complex", fc, "-map", "[outv]")
                if (hasAudio) args.addAll(listOf("-map", "[outa]"))
                val vEnc = ConverterFfmpegRuntime.pickBestEncoder(ConverterVideoFormat.MP4.preferredVideoEncoders, "mpeg4")
                ctrl.appendVideoEnc(args, vEnc, ConverterVideoQuality.HIGH, 0, ConverterVideoFormat.MP4)
                args.addAll(listOf("-pix_fmt", "yuv420p"))
                if (hasAudio) args.addAll(listOf("-c:a", "aac", "-b:a", "192k")) else args.add("-an")
                args.addAll(listOf("-movflags", "+faststart", outFile.absolutePath))
                val (ok, err) = runFfmpeg(ctrl, args, item.durationMs + (hold * 1000f).toLong(), 0, 1, outName)
                if (ok && outFile.exists() && outFile.length() > 1024L) {
                    val saved = ctrl.exportToolFile(outFile, outName, "video/mp4", true, false, "FREEZE MP4")
                    Pair(saved != null, if (saved != null) "נשמר: ${saved.savedLocation}" else "שגיאה בשמירה")
                } else Pair(false, err)
            } finally {
                inFile.delete(); outFile.delete()
            }
        }
    }

    fun runVideoHdrToSdrTonemap(ctrl: SonifyMediaConverterController, item: ConverterInputFile, vividBoost: Boolean) {
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        val outName = "${base}_SDR_FIX.mp4"
        ctrl.launchProToolTask(outName) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val inFile = ctrl.copyToolUri(item.uri, "hdr_in_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת הווידאו")
            val outFile = File(ctrl.tempWorkDir, "hdr_out_${System.currentTimeMillis()}.mp4")
            try {
                val hasAudio = MediaTimelineExtractor.fileHasAudioTrack(inFile)
                val vEnc = ConverterFfmpegRuntime.pickBestEncoder(ConverterVideoFormat.MP4.preferredVideoEncoders, "mpeg4")
                val vividPart = if (vividBoost) ",eq=contrast=1.08:saturation=1.18" else ""
                val primaryVf = "zscale=t=linear:npl=100,format=gbrpf32le,tonemap=tonemap=hable:desat=0,zscale=p=bt709:t=bt709:m=bt709:r=tv,format=yuv420p,scale=trunc(iw/2)*2:trunc(ih/2)*2$vividPart"
                val fallbackVf = "format=yuv420p,eq=gamma=1.18:contrast=1.14:saturation=${if (vividBoost) "1.28" else "1.14"},scale=trunc(iw/2)*2:trunc(ih/2)*2"

                fun execHdr(vf: String): Pair<Boolean, String> {
                    val args = mutableListOf("-y", "-i", inFile.absolutePath, "-vf", vf)
                    ctrl.appendVideoEnc(args, vEnc, ConverterVideoQuality.HIGH, 0, ConverterVideoFormat.MP4)
                    args.addAll(listOf("-pix_fmt", "yuv420p", "-colorspace", "bt709", "-color_primaries", "bt709", "-color_trc", "bt709"))
                    if (hasAudio) args.addAll(listOf("-c:a", "copy")) else args.add("-an")
                    args.addAll(listOf("-movflags", "+faststart", outFile.absolutePath))
                    return runFfmpeg(ctrl, args, item.durationMs, 0, 1, outName)
                }

                var (ok, err) = execHdr(primaryVf)
                if (!ok && !ctrl.isCancelledNow()) {
                    val fb = execHdr(fallbackVf)
                    ok = fb.first; err = fb.second
                }
                if (ok && outFile.exists() && outFile.length() > 1024L) {
                    val saved = ctrl.exportToolFile(outFile, outName, "video/mp4", true, false, "SDR MP4")
                    Pair(saved != null, if (saved != null) "הומר ל-SDR חי: ${saved.savedLocation}" else "שגיאה בשמירה")
                } else Pair(false, err)
            } finally {
                inFile.delete(); outFile.delete()
            }
        }
    }

    fun runAndroid17HevcOrVp9Encode(
        ctrl: SonifyMediaConverterController,
        item: ConverterInputFile,
        codecMode: String, // "HEVC" or "VP9"
        crfValue: Int
    ) {
        val isHevc = codecMode == "HEVC"
        val outExt = if (isHevc) "mp4" else "webm"
        val outMime = if (isHevc) "video/mp4" else "video/webm"
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        val outName = "${base}_${codecMode}.$outExt"
        ctrl.launchProToolTask(outName) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val inFile = ctrl.copyToolUri(item.uri, "hevc_in_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת הווידאו")
            val outFile = File(ctrl.tempWorkDir, "hevc_out_${System.currentTimeMillis()}.$outExt")
            try {
                val hasAudio = MediaTimelineExtractor.fileHasAudioTrack(inFile)
                val avail = ConverterFfmpegRuntime.availableEncoders()
                val vEnc = if (isHevc) {
                    listOf("hevc_mediacodec", "libx265", "libx264").firstOrNull { it in avail } ?: "libx264"
                } else {
                    listOf("libvpx-vp9", "libvpx", "libx264").firstOrNull { it in avail } ?: "libvpx"
                }
                val args = mutableListOf("-y", "-i", inFile.absolutePath, "-vf", "scale=trunc(iw/2)*2:trunc(ih/2)*2", "-c:v", vEnc)
                when (vEnc) {
                    "libx265" -> args.addAll(listOf("-crf", crfValue.coerceIn(18, 34).toString(), "-preset", "fast", "-tag:v", "hvc1"))
                    "hevc_mediacodec" -> args.addAll(listOf("-b:v", "2400k", "-tag:v", "hvc1"))
                    "libvpx-vp9", "libvpx" -> args.addAll(listOf("-b:v", "0", "-crf", crfValue.coerceIn(20, 38).toString(), "-deadline", "realtime", "-cpu-used", "6"))
                    else -> args.addAll(listOf("-crf", crfValue.coerceIn(18, 32).toString(), "-preset", "veryfast"))
                }
                args.addAll(listOf("-pix_fmt", "yuv420p"))
                if (hasAudio) {
                    val aEnc = if (isHevc) "aac" else ConverterFfmpegRuntime.pickBestEncoder(listOf("libopus", "libvorbis"), "aac")
                    args.addAll(listOf("-c:a", aEnc, "-b:a", "128k"))
                } else args.add("-an")
                if (isHevc) args.addAll(listOf("-movflags", "+faststart"))
                args.add(outFile.absolutePath)

                val (ok, err) = runFfmpeg(ctrl, args, item.durationMs, 0, 1, outName)
                if (ok && outFile.exists() && outFile.length() > 1024L) {
                    val saved = ctrl.exportToolFile(outFile, outName, outMime, true, false, codecMode)
                    Pair(saved != null, if (saved != null) "נשמר ($vEnc): ${saved.savedLocation}" else "שגיאה בשמירה")
                } else Pair(false, err)
            } finally {
                inFile.delete(); outFile.delete()
            }
        }
    }

    fun runImageSmartBackgroundRemove(
        ctrl: SonifyMediaConverterController,
        imageUris: List<Uri>,
        sensitivity: Float,
        featherPx: Float,
        bgMode: String // "TRANSPARENT", "WHITE", "BLACK", "STUDIO_BLUE"
    ) {
        if (imageUris.isEmpty()) { ctrl.showToolBanner("בחר לפחות תמונה אחת"); return }
        ctrl.launchProToolTask("חותך רקע ל-PNG...", totalSteps = imageUris.size) {
            var okCount = 0
            for ((i, uri) in imageUris.withIndex()) {
                if (ctrl.isCancelledNow()) break
                val rawName = queryDisplayName(ctrl.appContext, uri).substringBeforeLast(".")
                val outName = "${ctrl.cleanFileName(rawName)}_NOBG.png"
                ctrl.reportToolProgress(i, imageUris.size, outName, 0.25f)
                val srcBmp = runCatching {
                    ctrl.appContext.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                }.getOrNull() ?: continue
                val tuning = CutoutTuning(
                    sensitivity = sensitivity.coerceIn(0.22f, 0.88f),
                    edgeFeatherPx = featherPx.coerceIn(0.5f, 3.5f),
                    removeInteriorHoles = true,
                    decontaminateHalo = true,
                    autoFramePortrait = false
                )
                val cutout = PrecisionArtistCutoutEngine.extractArtistCutout(
                    context = ctrl.appContext,
                    sourceBitmap = srcBmp,
                    sourceKey = "${uri}_${System.currentTimeMillis()}",
                    tuning = tuning
                )
                val finalBmp = if (bgMode == "TRANSPARENT") {
                    cutout
                } else {
                    val bgColor = when (bgMode) {
                        "WHITE" -> AndroidColor.WHITE
                        "BLACK" -> AndroidColor.rgb(12, 14, 20)
                        else -> AndroidColor.rgb(18, 42, 76)
                    }
                    Bitmap.createBitmap(cutout.width, cutout.height, Bitmap.Config.ARGB_8888).also { out ->
                        val c = Canvas(out)
                        c.drawColor(bgColor)
                        c.drawBitmap(cutout, 0f, 0f, null)
                    }
                }
                val tmp = File(ctrl.tempWorkDir, "nobg_${i}_${System.currentTimeMillis()}.png")
                try {
                    FileOutputStream(tmp).use { finalBmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    if (ctrl.exportToolFile(tmp, outName, "image/png", false, true, "PNG") != null) okCount++
                } finally {
                    tmp.delete()
                    if (finalBmp !== cutout) finalBmp.recycle()
                    if (cutout !== srcBmp) cutout.recycle()
                    srcBmp.recycle()
                }
                ctrl.reportToolProgress(i, imageUris.size, outName, 1f)
            }
            Pair(okCount > 0, "נחתכו $okCount/${imageUris.size} תמונות ללא רקע!")
        }
    }

    fun runImageCropOrCircleAvatar(
        ctrl: SonifyMediaConverterController,
        imageUris: List<Uri>,
        cropMode: String // "CIRCLE_PNG", "1:1", "4:5", "9:16", "16:9"
    ) {
        if (imageUris.isEmpty()) { ctrl.showToolBanner("בחר תמונה מהגלריה"); return }
        ctrl.launchProToolTask("חותך תמונה...", totalSteps = imageUris.size) {
            var okCount = 0
            for ((i, uri) in imageUris.withIndex()) {
                if (ctrl.isCancelledNow()) break
                val rawName = queryDisplayName(ctrl.appContext, uri).substringBeforeLast(".")
                val isCircle = cropMode == "CIRCLE_PNG"
                val ext = if (isCircle) "png" else "jpg"
                val mime = if (isCircle) "image/png" else "image/jpeg"
                val outName = "${ctrl.cleanFileName(rawName)}_${if (isCircle) "AVATAR" else "CROP"}.$ext"
                val src = runCatching {
                    ctrl.appContext.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                }.getOrNull() ?: continue
                val ratio = when (cropMode) {
                    "4:5" -> 4f / 5f
                    "9:16" -> 9f / 16f
                    "16:9" -> 16f / 9f
                    else -> 1f
                }
                val srcR = src.width.toFloat() / src.height.coerceAtLeast(1).toFloat()
                val (cw, ch, cx, cy) = if (srcR > ratio) {
                    val nw = (src.height * ratio).toInt().coerceAtLeast(1)
                    listOf(nw, src.height, (src.width - nw) / 2, 0)
                } else {
                    val nh = (src.width / ratio).toInt().coerceAtLeast(1)
                    listOf(src.width, nh, 0, (src.height - nh) / 2)
                }
                val cropped = Bitmap.createBitmap(src, cx, cy, cw, ch)
                src.recycle()
                val outBmp = if (isCircle) {
                    val sz = min(cropped.width, cropped.height).coerceAtMost(1080)
                    val sq = Bitmap.createScaledBitmap(cropped, sz, sz, true)
                    cropped.recycle()
                    Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888).also { circ ->
                        val canvas = Canvas(circ)
                        val clip = android.graphics.Path().apply { addCircle(sz / 2f, sz / 2f, sz / 2f, android.graphics.Path.Direction.CW) }
                        canvas.clipPath(clip)
                        canvas.drawBitmap(sq, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG))
                        sq.recycle()
                    }
                } else cropped
                val tmp = File(ctrl.tempWorkDir, "crop_${i}_${System.currentTimeMillis()}.$ext")
                try {
                    FileOutputStream(tmp).use {
                        outBmp.compress(if (isCircle) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 94, it)
                    }
                    if (ctrl.exportToolFile(tmp, outName, mime, false, true, ext.uppercase()) != null) okCount++
                } finally {
                    tmp.delete(); outBmp.recycle()
                }
            }
            Pair(okCount > 0, "נשמרו $okCount/${imageUris.size} תמונות חתוכות!")
        }
    }

    fun runImagePrivacyOrStoryFrame(
        ctrl: SonifyMediaConverterController,
        imageUris: List<Uri>,
        mode: String // "STORY_BLUR", "PIXEL_TOP", "PIXEL_CENTER", "PIXEL_BOTTOM"
    ) {
        if (imageUris.isEmpty()) { ctrl.showToolBanner("בחר תמונה מהגלריה"); return }
        ctrl.launchProToolTask("מעבד תמונה...", totalSteps = imageUris.size) {
            var okCount = 0
            for ((i, uri) in imageUris.withIndex()) {
                if (ctrl.isCancelledNow()) break
                val rawName = queryDisplayName(ctrl.appContext, uri).substringBeforeLast(".")
                val outName = "${ctrl.cleanFileName(rawName)}_${mode}.jpg"
                val src = runCatching {
                    ctrl.appContext.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                }.getOrNull() ?: continue
                val outBmp = if (mode == "STORY_BLUR") {
                    val tw = 1080; val th = 1920
                    val res = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
                    val c = Canvas(res)
                    val tiny = Bitmap.createScaledBitmap(src, 36, 64, true)
                    val blurredBg = Bitmap.createScaledBitmap(tiny, tw, th, true)
                    tiny.recycle()
                    c.drawBitmap(blurredBg, 0f, 0f, null)
                    blurredBg.recycle()
                    c.drawColor(AndroidColor.argb(95, 6, 10, 18))
                    val scale = min((tw * 0.92f) / src.width.toFloat(), (th * 0.78f) / src.height.toFloat())
                    val fw = src.width * scale; val fh = src.height * scale
                    val left = (tw - fw) / 2f; val top = (th - fh) / 2f
                    c.drawBitmap(src, null, RectF(left, top, left + fw, top + fh), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                    res
                } else {
                    val mut = src.copy(Bitmap.Config.ARGB_8888, true)
                    val regH = (mut.height * 0.34f).toInt().coerceAtLeast(16)
                    val regY = when (mode) {
                        "PIXEL_TOP" -> 0
                        "PIXEL_BOTTOM" -> (mut.height - regH).coerceAtLeast(0)
                        else -> (mut.height - regH) / 2
                    }
                    val strip = Bitmap.createBitmap(mut, 0, regY, mut.width, regH)
                    val pixSmall = Bitmap.createScaledBitmap(strip, max(8, strip.width / 26), max(4, strip.height / 26), false)
                    val pixBack = Bitmap.createScaledBitmap(pixSmall, strip.width, strip.height, false)
                    Canvas(mut).drawBitmap(pixBack, 0f, regY.toFloat(), null)
                    strip.recycle(); pixSmall.recycle(); pixBack.recycle()
                    mut
                }
                src.recycle()
                val tmp = File(ctrl.tempWorkDir, "ipriv_${i}_${System.currentTimeMillis()}.jpg")
                try {
                    FileOutputStream(tmp).use { outBmp.compress(Bitmap.CompressFormat.JPEG, 94, it) }
                    if (ctrl.exportToolFile(tmp, outName, "image/jpeg", false, true, "JPG") != null) okCount++
                } finally {
                    tmp.delete(); outBmp.recycle()
                }
            }
            Pair(okCount > 0, "נשמרו $okCount/${imageUris.size} תמונות!")
        }
    }

    fun runImagePolaroidOrMeme(
        ctrl: SonifyMediaConverterController,
        imageUris: List<Uri>,
        isPolaroid: Boolean,
        darkFrame: Boolean,
        topText: String,
        bottomText: String
    ) {
        if (imageUris.isEmpty()) { ctrl.showToolBanner("בחר תמונה מהגלריה"); return }
        ctrl.launchProToolTask(if (isPolaroid) "יוצר פולארויד..." else "יוצר מם...", totalSteps = imageUris.size) {
            var okCount = 0
            for ((i, uri) in imageUris.withIndex()) {
                if (ctrl.isCancelledNow()) break
                val rawName = queryDisplayName(ctrl.appContext, uri).substringBeforeLast(".")
                val outName = "${ctrl.cleanFileName(rawName)}_${if (isPolaroid) "POLAROID" else "MEME"}.jpg"
                val src = runCatching {
                    ctrl.appContext.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                }.getOrNull() ?: continue
                val outBmp = if (isPolaroid) {
                    val targetW = 1080
                    val pad = 64
                    val bottomH = 220
                    val innerW = targetW - pad * 2
                    val innerH = (innerW * (src.height.toFloat() / src.width.coerceAtLeast(1).toFloat())).roundToInt().coerceIn(600, 1280)
                    val totalH = pad + innerH + bottomH
                    Bitmap.createBitmap(targetW, totalH, Bitmap.Config.ARGB_8888).also { card ->
                        val c = Canvas(card)
                        c.drawColor(if (darkFrame) AndroidColor.rgb(18, 20, 26) else AndroidColor.rgb(248, 246, 240))
                        c.drawBitmap(src, null, RectF(pad.toFloat(), pad.toFloat(), (pad + innerW).toFloat(), (pad + innerH).toFloat()), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                        val caption = bottomText.ifBlank { topText }.trim()
                        if (caption.isNotBlank()) {
                            val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                color = if (darkFrame) AndroidColor.WHITE else AndroidColor.rgb(26, 26, 30)
                                textSize = 52f
                                textAlign = Paint.Align.CENTER
                                typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
                            }
                            c.drawText(caption.take(36), targetW / 2f, pad + innerH + bottomH * 0.60f, tp)
                        }
                    }
                } else {
                    val maxW = 1280
                    val scale = if (src.width > maxW) maxW.toFloat() / src.width.toFloat() else 1f
                    val bw = (src.width * scale).roundToInt().coerceAtLeast(240)
                    val bh = (src.height * scale).roundToInt().coerceAtLeast(240)
                    Bitmap.createScaledBitmap(src, bw, bh, true).copy(Bitmap.Config.ARGB_8888, true).also { m ->
                        val c = Canvas(m)
                        val fontSize = (min(bw, bh) * 0.088f).coerceIn(32f, 92f)
                        val strokeP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = AndroidColor.BLACK; style = Paint.Style.STROKE; strokeWidth = fontSize * 0.14f
                            textSize = fontSize; textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                        }
                        val fillP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = AndroidColor.WHITE; style = Paint.Style.FILL
                            textSize = fontSize; textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                        }
                        if (topText.isNotBlank()) {
                            c.drawText(topText.trim().take(34), bw / 2f, fontSize * 1.25f, strokeP)
                            c.drawText(topText.trim().take(34), bw / 2f, fontSize * 1.25f, fillP)
                        }
                        if (bottomText.isNotBlank()) {
                            c.drawText(bottomText.trim().take(34), bw / 2f, bh - fontSize * 0.45f, strokeP)
                            c.drawText(bottomText.trim().take(34), bw / 2f, bh - fontSize * 0.45f, fillP)
                        }
                    }
                }
                src.recycle()
                val tmp = File(ctrl.tempWorkDir, "pm_${i}_${System.currentTimeMillis()}.jpg")
                try {
                    FileOutputStream(tmp).use { outBmp.compress(Bitmap.CompressFormat.JPEG, 94, it) }
                    if (ctrl.exportToolFile(tmp, outName, "image/jpeg", false, true, "JPG") != null) okCount++
                } finally {
                    tmp.delete(); outBmp.recycle()
                }
            }
            Pair(okCount > 0, "נשמרו $okCount/${imageUris.size} עיצובים!")
        }
    }

    fun runImageBatchWatermark(
        ctrl: SonifyMediaConverterController,
        imageUris: List<Uri>,
        text: String,
        logoUri: Uri?,
        position: WatermarkPosition,
        opacity: Float
    ) {
        if (imageUris.isEmpty()) { ctrl.showToolBanner("בחר תמונות לסימן מים"); return }
        ctrl.launchProToolTask("מטביע סימן מים...", totalSteps = imageUris.size) {
            val logoBmp = logoUri?.let { u ->
                runCatching { ctrl.appContext.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it) } }.getOrNull()
            }
            var okCount = 0
            try {
                for ((i, uri) in imageUris.withIndex()) {
                    if (ctrl.isCancelledNow()) break
                    val rawName = queryDisplayName(ctrl.appContext, uri).substringBeforeLast(".")
                    val outName = "${ctrl.cleanFileName(rawName)}_WM.jpg"
                    val src = runCatching {
                        ctrl.appContext.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                    }.getOrNull() ?: continue
                    val mut = src.copy(Bitmap.Config.ARGB_8888, true)
                    src.recycle()
                    val c = Canvas(mut)
                    val alphaInt = (opacity.coerceIn(0.15f, 1f) * 255f).roundToInt()
                    val pad = (min(mut.width, mut.height) * 0.04f).coerceAtLeast(18f)

                    if (logoBmp != null) {
                        val lw = (mut.width * 0.20f).roundToInt().coerceIn(64, 320)
                        val lh = (lw * (logoBmp.height.toFloat() / logoBmp.width.coerceAtLeast(1).toFloat())).roundToInt().coerceAtLeast(32)
                        val (lx, ly) = when (position) {
                            WatermarkPosition.TOP_LEFT -> pad to pad
                            WatermarkPosition.TOP_RIGHT -> (mut.width - lw - pad) to pad
                            WatermarkPosition.BOTTOM_LEFT -> pad to (mut.height - lh - pad)
                            WatermarkPosition.BOTTOM_RIGHT -> (mut.width - lw - pad) to (mut.height - lh - pad)
                            WatermarkPosition.CENTER -> ((mut.width - lw) / 2f) to ((mut.height - lh) / 2f)
                        }
                        val lp = Paint(Paint.ANTI_ALIAS_FLAG).apply { alpha = alphaInt }
                        c.drawBitmap(logoBmp, null, RectF(lx, ly, lx + lw, ly + lh), lp)
                    } else if (text.isNotBlank()) {
                        val fs = (min(mut.width, mut.height) * 0.055f).coerceIn(22f, 80f)
                        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = AndroidColor.WHITE; alpha = alphaInt; textSize = fs
                            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                            setShadowLayer(6f, 2f, 2f, AndroidColor.argb(alphaInt, 0, 0, 0))
                        }
                        val tx = when (position) {
                            WatermarkPosition.TOP_LEFT, WatermarkPosition.BOTTOM_LEFT -> { tp.textAlign = Paint.Align.LEFT; pad }
                            WatermarkPosition.TOP_RIGHT, WatermarkPosition.BOTTOM_RIGHT -> { tp.textAlign = Paint.Align.RIGHT; mut.width - pad }
                            WatermarkPosition.CENTER -> { tp.textAlign = Paint.Align.CENTER; mut.width / 2f }
                        }
                        val ty = when (position) {
                            WatermarkPosition.TOP_LEFT, WatermarkPosition.TOP_RIGHT -> pad + fs
                            WatermarkPosition.BOTTOM_LEFT, WatermarkPosition.BOTTOM_RIGHT -> mut.height - pad
                            WatermarkPosition.CENTER -> mut.height / 2f + fs * 0.35f
                        }
                        c.drawText(text.trim().take(36), tx, ty, tp)
                    }

                    val tmp = File(ctrl.tempWorkDir, "iwm_${i}_${System.currentTimeMillis()}.jpg")
                    try {
                        FileOutputStream(tmp).use { mut.compress(Bitmap.CompressFormat.JPEG, 94, it) }
                        if (ctrl.exportToolFile(tmp, outName, "image/jpeg", false, true, "WM JPG") != null) okCount++
                    } finally {
                        tmp.delete(); mut.recycle()
                    }
                }
            } finally {
                logoBmp?.recycle()
            }
            Pair(okCount > 0, "הוטבע סימן מים ב-$okCount/${imageUris.size} תמונות!")
        }
    }

    fun runImageInstagramGridSplit(ctrl: SonifyMediaConverterController, imageUri: Uri, cols: Int, rows: Int) {
        val safeC = cols.coerceIn(2, 3)
        val safeR = rows.coerceIn(1, 3)
        val total = safeC * safeR
        ctrl.launchProToolTask("מפצל תמונה ל-${safeC}x${safeR}...", totalSteps = total) {
            val src = runCatching {
                ctrl.appContext.contentResolver.openInputStream(imageUri)?.use { BitmapFactory.decodeStream(it) }
            }.getOrNull() ?: return@launchProToolTask Pair(false, "שגיאה בקריאת התמונה")
            val rawName = ctrl.cleanFileName(queryDisplayName(ctrl.appContext, imageUri).substringBeforeLast("."))
            var okCount = 0
            try {
                val targetRatio = safeC.toFloat() / safeR.toFloat()
                val srcRatio = src.width.toFloat() / src.height.coerceAtLeast(1).toFloat()
                val (cw, ch, cx, cy) = if (srcRatio > targetRatio) {
                    val nw = (src.height * targetRatio).toInt().coerceAtLeast(safeC)
                    listOf(nw, src.height, (src.width - nw) / 2, 0)
                } else {
                    val nh = (src.width / targetRatio).toInt().coerceAtLeast(safeR)
                    listOf(src.width, nh, 0, (src.height - nh) / 2)
                }
                val tileW = (cw / safeC).coerceAtLeast(32)
                val tileH = (ch / safeR).coerceAtLeast(32)
                var idx = 0
                for (r in 0 until safeR) {
                    for (c in 0 until safeC) {
                        if (ctrl.isCancelledNow()) break
                        val tile = Bitmap.createBitmap(src, cx + c * tileW, cy + r * tileH, tileW, tileH)
                        val name = "${rawName}_Grid_${r + 1}_${c + 1}.jpg"
                        val tmp = File(ctrl.tempWorkDir, "grid_${idx}_${System.currentTimeMillis()}.jpg")
                        try {
                            FileOutputStream(tmp).use { tile.compress(Bitmap.CompressFormat.JPEG, 95, it) }
                            if (ctrl.exportToolFile(tmp, name, "image/jpeg", false, true, "GRID") != null) okCount++
                        } finally {
                            tmp.delete(); tile.recycle()
                        }
                        ctrl.reportToolProgress(idx, total, name, 1f)
                        idx++
                    }
                }
                Pair(okCount > 0, "נשמרו $okCount/$total אריחי גריד לגלריה!")
            } finally {
                src.recycle()
            }
        }
    }

    fun runPdfMergeAndCompress(
        ctrl: SonifyMediaConverterController,
        pdfUris: List<Uri>,
        outputTitle: String,
        jpegQuality: Int
    ) {
        if (pdfUris.isEmpty()) { ctrl.showToolBanner("בחר קובץ PDF אחד או יותר"); return }
        val cleanTitle = ctrl.cleanFileName(outputTitle.ifBlank { "Sonify_Merged_PDF" })
        val outName = "$cleanTitle.pdf"
        ctrl.launchProToolTask(outName, totalSteps = pdfUris.size) {
            val outPdf = PdfDocument()
            val outFile = File(ctrl.tempWorkDir, "mpdf_${System.currentTimeMillis()}.pdf")
            var totalPages = 0
            try {
                for ((docIdx, uri) in pdfUris.withIndex()) {
                    if (ctrl.isCancelledNow()) break
                    val localPdf = ctrl.copyToolUri(uri, "mpdf_in_${docIdx}_${System.currentTimeMillis()}.pdf") ?: continue
                    try {
                        val pfd = ParcelFileDescriptor.open(localPdf, ParcelFileDescriptor.MODE_READ_ONLY)
                        val renderer = PdfRenderer(pfd)
                        try {
                            for (p in 0 until renderer.pageCount) {
                                if (ctrl.isCancelledNow()) break
                                val page = renderer.openPage(p)
                                val scale = if (jpegQuality <= 60) 1.15f else 1.5f
                                val w = (page.width * scale).toInt().coerceIn(480, 1440)
                                val h = (page.height * scale).toInt().coerceIn(640, 2040)
                                val rawBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                                rawBmp.eraseColor(AndroidColor.WHITE)
                                page.render(rawBmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                page.close()
                                // Re-compress page bitmap to control final PDF file size
                                val baos = ByteArrayOutputStream()
                                rawBmp.compress(Bitmap.CompressFormat.JPEG, jpegQuality.coerceIn(40, 95), baos)
                                rawBmp.recycle()
                                val compBytes = baos.toByteArray()
                                val compBmp = BitmapFactory.decodeByteArray(compBytes, 0, compBytes.size)
                                if (compBmp != null) {
                                    totalPages++
                                    val newPage = outPdf.startPage(PdfDocument.PageInfo.Builder(compBmp.width, compBmp.height, totalPages).create())
                                    newPage.canvas.drawBitmap(compBmp, 0f, 0f, null)
                                    outPdf.finishPage(newPage)
                                    compBmp.recycle()
                                }
                            }
                        } finally {
                            renderer.close(); pfd.close()
                        }
                    } finally {
                        localPdf.delete()
                    }
                    ctrl.reportToolProgress(docIdx, pdfUris.size, outName, 1f)
                }
                if (totalPages == 0) return@launchProToolTask Pair(false, "לא נמצאו עמודים תקינים ב-PDF")
                FileOutputStream(outFile).use { outPdf.writeTo(it) }
                val saved = ctrl.exportToolFile(outFile, outName, "application/pdf", false, false, "PDF")
                Pair(saved != null, if (saved != null) "אוחד ונשמר ($totalPages עמודים): ${saved.savedLocation}" else "שגיאה בשמירת PDF")
            } finally {
                outPdf.close(); outFile.delete()
            }
        }
    }

    fun runYoutubeThumbnailGenerator(
        ctrl: SonifyMediaConverterController,
        videoItem: ConverterInputFile?,
        photoUri: Uri?,
        timestampSec: Float,
        headline: String,
        badgeText: String,
        accentHex: Int
    ) {
        val outName = "Sonify_Thumbnail_${System.currentTimeMillis() % 100000}.jpg"
        ctrl.launchProToolTask(outName) {
            val srcBmp: Bitmap = when {
                photoUri != null -> ctrl.appContext.contentResolver.openInputStream(photoUri)?.use { BitmapFactory.decodeStream(it) }
                videoItem != null -> {
                    val mmr = MediaMetadataRetriever()
                    try {
                        mmr.setDataSource(ctrl.appContext, videoItem.uri)
                        mmr.getFrameAtTime((timestampSec.coerceAtLeast(0f) * 1_000_000f).toLong(), MediaMetadataRetriever.OPTION_CLOSEST)
                            ?: mmr.getFrameAtTime(0L)
                    } catch (_: Exception) { null } finally { runCatching { mmr.release() } }
                }
                else -> null
            } ?: return@launchProToolTask Pair(false, "בחר סרטון או תמונה ליצירת טאמבנייל")

            val tw = 1280; val th = 720
            val out = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
            val tmp = File(ctrl.tempWorkDir, "thumb_${System.currentTimeMillis()}.jpg")
            try {
                val c = Canvas(out)
                // Center-crop fill 1280x720
                val srcR = srcBmp.width.toFloat() / srcBmp.height.coerceAtLeast(1).toFloat()
                val dstR = tw.toFloat() / th.toFloat()
                val crop = if (srcR > dstR) {
                    val nw = (srcBmp.height * dstR).toInt()
                    Rect((srcBmp.width - nw) / 2, 0, (srcBmp.width + nw) / 2, srcBmp.height)
                } else {
                    val nh = (srcBmp.width / dstR).toInt()
                    Rect(0, (srcBmp.height - nh) / 2, srcBmp.width, (srcBmp.height + nh) / 2)
                }
                c.drawBitmap(srcBmp, crop, RectF(0f, 0f, tw.toFloat(), th.toFloat()), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                // Dramatic bottom vignette gradient for instant title readability
                val grad = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = android.graphics.LinearGradient(
                        0f, th * 0.35f, 0f, th.toFloat(),
                        AndroidColor.TRANSPARENT, AndroidColor.argb(235, 6, 8, 14),
                        android.graphics.Shader.TileMode.CLAMP
                    )
                }
                c.drawRect(0f, th * 0.35f, tw.toFloat(), th.toFloat(), grad)
                // Glowing Accent Border
                c.drawRect(8f, 8f, tw - 8f, th - 8f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = accentHex; style = Paint.Style.STROKE; strokeWidth = 10f
                })
                // Corner Badge
                if (badgeText.isNotBlank()) {
                    val bp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = AndroidColor.BLACK; textSize = 36f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    }
                    val bw = bp.measureText(badgeText.take(18)) + 48f
                    c.drawRoundRect(RectF(42f, 42f, 42f + bw, 108f), 16f, 16f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentHex })
                    c.drawText(badgeText.take(18), 66f, 88f, bp)
                }
                // Bold Headline
                if (headline.isNotBlank()) {
                    val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = AndroidColor.WHITE; textSize = 86f; textAlign = Paint.Align.CENTER
                        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                        setShadowLayer(16f, 0f, 6f, AndroidColor.BLACK)
                    }
                    val txt = headline.trim().take(30)
                    while (tp.measureText(txt) > tw * 0.88f && tp.textSize > 42f) tp.textSize *= 0.92f
                    c.drawText(txt, tw / 2f, th - 72f, tp)
                }
                FileOutputStream(tmp).use { out.compress(Bitmap.CompressFormat.JPEG, 95, it) }
                val saved = ctrl.exportToolFile(tmp, outName, "image/jpeg", false, true, "THUMB")
                Pair(saved != null, if (saved != null) "טאמבנייל HD נשמר: ${saved.savedLocation}" else "שגיאה בשמירה")
            } finally {
                srcBmp.recycle(); out.recycle(); tmp.delete()
            }
        }
    }

    fun runChapterListSplit(
        ctrl: SonifyMediaConverterController,
        item: ConverterInputFile,
        chaptersText: String,
        targetAudioFmt: ConverterAudioFormat
    ) {
        val totalSec = (item.durationMs / 1000f).coerceAtLeast(1f)
        val parsed = chaptersText.lines().mapNotNull { line ->
            val m = Regex("(?:(\\d{1,2}):)?(\\d{1,2}):(\\d{2})\\s*[-–:|]?\\s*(.*)").find(line.trim()) ?: return@mapNotNull null
            val h = m.groupValues[1].toIntOrNull() ?: 0
            val mi = m.groupValues[2].toIntOrNull() ?: 0
            val s = m.groupValues[3].toIntOrNull() ?: 0
            val sec = (h * 3600 + mi * 60 + s).toFloat()
            val lbl = m.groupValues[4].trim().ifBlank { "Chapter" }
            if (sec < totalSec - 0.3f) sec to lbl else null
        }.distinctBy { it.first.roundToInt() }.sortedBy { it.first }

        if (parsed.isEmpty()) {
            ctrl.showToolBanner("הדבק לפחות פרק אחד בפורמט 0:00 שם פרק")
            return
        }
        val isVid = item.isVideo
        val ext = if (isVid) "mp4" else targetAudioFmt.ext
        val mime = if (isVid) "video/mp4" else targetAudioFmt.mime
        ctrl.launchProToolTask("מפצל ל-${parsed.size} פרקים...", totalSteps = parsed.size) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val inFile = ctrl.copyToolUri(item.uri, "chap_in_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת הקובץ")
            var okCount = 0
            try {
                for (i in parsed.indices) {
                    if (ctrl.isCancelledNow()) break
                    val (st, chName) = parsed[i]
                    val en = if (i + 1 < parsed.size) parsed[i + 1].first else totalSec
                    val dur = (en - st).coerceAtLeast(0.4f)
                    val outName = "${String.format(Locale.US, "%02d", i + 1)}_${ctrl.cleanFileName(chName)}.$ext"
                    val outF = File(ctrl.tempWorkDir, "ch_${i}_${System.currentTimeMillis()}.$ext")
                    val args = mutableListOf(
                        "-y",
                        "-ss", String.format(Locale.US, "%.2f", st),
                        "-i", inFile.absolutePath,
                        "-t", String.format(Locale.US, "%.2f", dur)
                    )
                    if (isVid) {
                        val vEnc = ConverterFfmpegRuntime.pickBestEncoder(ConverterVideoFormat.MP4.preferredVideoEncoders, "mpeg4")
                        ctrl.appendVideoEnc(args, vEnc, ConverterVideoQuality.HIGH, 0, ConverterVideoFormat.MP4)
                        args.addAll(listOf("-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a", "192k", "-movflags", "+faststart"))
                    } else {
                        val aEnc = ConverterFfmpegRuntime.pickBestEncoder(targetAudioFmt.preferredEncoders, "aac")
                        args.addAll(listOf("-vn", "-map", "0:a:0", "-c:a", aEnc))
                        if (!targetAudioFmt.isLossless) args.addAll(listOf("-b:a", "256k"))
                        args.addAll(listOf("-metadata", "title=$chName"))
                    }
                    args.add(outF.absolutePath)
                    if (runFfmpeg(ctrl, args, (dur * 1000f).toLong(), i, parsed.size, outName).first && outF.exists()) {
                        if (ctrl.exportToolFile(outF, outName, mime, isVid, false, "CH ${ext.uppercase()}") != null) okCount++
                    }
                    outF.delete()
                }
                Pair(okCount > 0, "פוצלו ונשמרו $okCount/${parsed.size} פרקים!")
            } finally {
                inFile.delete()
            }
        }
    }

    fun runCreatorExportPackX4(ctrl: SonifyMediaConverterController, item: ConverterInputFile, headline: String) {
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        ctrl.launchProToolTask("מייצא חבילת יוצר x4...", totalSteps = 4) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val inFile = ctrl.copyToolUri(item.uri, "cp4_in_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת הקובץ")
            var okCount = 0
            try {
                val vEnc = ConverterFfmpegRuntime.pickBestEncoder(ConverterVideoFormat.MP4.preferredVideoEncoders, "mpeg4")
                val hasAudio = MediaTimelineExtractor.fileHasAudioTrack(inFile)

                // 1. Reels 9:16 Blur-BG
                val reelsF = File(ctrl.tempWorkDir, "cp4_reels_${System.currentTimeMillis()}.mp4")
                val reelsFc = "[0:v]split[bg][fg];[bg]scale=720:1280:force_original_aspect_ratio=increase,crop=720:1280,boxblur=18:5[bgb];[fg]scale=720:1280:force_original_aspect_ratio=decrease[fgs];[bgb][fgs]overlay=(W-w)/2:(H-h)/2[outv]"
                val rArgs = mutableListOf("-y", "-i", inFile.absolutePath, "-filter_complex", reelsFc, "-map", "[outv]")
                if (hasAudio) rArgs.addAll(listOf("-map", "0:a:0", "-c:a", "aac", "-b:a", "192k")) else rArgs.add("-an")
                ctrl.appendVideoEnc(rArgs, vEnc, ConverterVideoQuality.HIGH, 0, ConverterVideoFormat.MP4)
                rArgs.addAll(listOf("-pix_fmt", "yuv420p", "-movflags", "+faststart", reelsF.absolutePath))
                if (runFfmpeg(ctrl, rArgs, item.durationMs, 0, 4, "${base}_REELS.mp4").first && reelsF.exists()) {
                    if (ctrl.exportToolFile(reelsF, "${base}_REELS.mp4", "video/mp4", true, false, "REELS") != null) okCount++
                }
                reelsF.delete()

                // 2. WhatsApp <15MB
                val waF = File(ctrl.tempWorkDir, "cp4_wa_${System.currentTimeMillis()}.mp4")
                val durSec = (item.durationMs / 1000.0).coerceAtLeast(3.0)
                val waKbps = (((14.2 * 8192.0) / durSec).toInt() - 128).coerceIn(280, 2600)
                val wArgs = mutableListOf("-y", "-i", inFile.absolutePath, "-vf", "scale=-2:min(ih\\,720)")
                ctrl.appendVideoEnc(wArgs, vEnc, ConverterVideoQuality.BALANCED, waKbps, ConverterVideoFormat.MP4)
                wArgs.addAll(listOf("-pix_fmt", "yuv420p"))
                if (hasAudio) wArgs.addAll(listOf("-c:a", "aac", "-b:a", "128k")) else wArgs.add("-an")
                wArgs.addAll(listOf("-movflags", "+faststart", waF.absolutePath))
                if (runFfmpeg(ctrl, wArgs, item.durationMs, 1, 4, "${base}_WA.mp4").first && waF.exists()) {
                    if (ctrl.exportToolFile(waF, "${base}_WA.mp4", "video/mp4", true, false, "WA MP4") != null) okCount++
                }
                waF.delete()

                // 3. MP3 Soundtrack
                if (hasAudio) {
                    val mp3F = File(ctrl.tempWorkDir, "cp4_a_${System.currentTimeMillis()}.mp3")
                    val mp3Enc = ConverterFfmpegRuntime.pickBestEncoder(listOf("libmp3lame"), "aac")
                    if (runFfmpeg(ctrl, listOf("-y", "-i", inFile.absolutePath, "-vn", "-c:a", mp3Enc, "-b:a", "256k", mp3F.absolutePath), item.durationMs, 2, 4, "${base}_AUDIO.mp3").first && mp3F.exists()) {
                        if (ctrl.exportToolFile(mp3F, "${base}_AUDIO.mp3", "audio/mpeg", false, false, "MP3") != null) okCount++
                    }
                    mp3F.delete()
                }

                // 4. HD Thumbnail JPG
                val mmr = MediaMetadataRetriever()
                val thumbF = File(ctrl.tempWorkDir, "cp4_th_${System.currentTimeMillis()}.jpg")
                try {
                    mmr.setDataSource(inFile.absolutePath)
                    val frame = mmr.getFrameAtTime((item.durationMs * 350L).coerceAtLeast(0L), MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: mmr.getFrameAtTime(0L)
                    if (frame != null) {
                        val out = Bitmap.createScaledBitmap(frame, 1280, 720, true).copy(Bitmap.Config.ARGB_8888, true)
                        frame.recycle()
                        if (headline.isNotBlank()) {
                            val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                color = AndroidColor.WHITE; textSize = 74f; textAlign = Paint.Align.CENTER
                                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                                setShadowLayer(12f, 0f, 4f, AndroidColor.BLACK)
                            }
                            Canvas(out).drawText(headline.trim().take(28), 640f, 650f, tp)
                        }
                        FileOutputStream(thumbF).use { out.compress(Bitmap.CompressFormat.JPEG, 94, it) }
                        out.recycle()
                        if (ctrl.exportToolFile(thumbF, "${base}_THUMB.jpg", "image/jpeg", false, true, "THUMB") != null) okCount++
                    }
                } finally {
                    runCatching { mmr.release() }; thumbF.delete()
                }
                ctrl.reportToolProgress(3, 4, "${base}_THUMB.jpg", 1f)
                Pair(okCount > 0, "חבילת היוצר מוכנה — נשמרו $okCount/4 קבצים!")
            } finally {
                inFile.delete()
            }
        }
    }

    fun inspectLoudnessAndAndroid17Hardware(context: Context, item: ConverterInputFile?): LoudnessAndHardwareReport {
        // 1. Scan real Android Hardware MediaCodecs (Android 15/16/17 ready!)
        var hevcHw = false; var av1Hw = false; var vp9Hw = false
        val hwList = mutableListOf<String>()
        runCatching {
            val list = MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos
            for (info in list) {
                if (!info.isEncoder) continue
                val isHw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    info.isHardwareAccelerated
                } else {
                    !info.name.startsWith("OMX.google.", true) && !info.name.startsWith("c2.android.", true)
                }
                if (!isHw) continue
                for (type in info.supportedTypes) {
                    when {
                        type.equals("video/hevc", true) -> { hevcHw = true; if ("HEVC" !in hwList) hwList.add("HEVC") }
                        type.equals("video/av01", true) -> { av1Hw = true; if ("AV1" !in hwList) hwList.add("AV1") }
                        type.equals("video/x-vnd.on2.vp9", true) -> { vp9Hw = true; if ("VP9" !in hwList) hwList.add("VP9") }
                        type.equals("video/avc", true) -> if ("H.264" !in hwList) hwList.add("H.264")
                    }
                }
            }
        }
        val androidLbl = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
        val hwSummary = if (hwList.isEmpty()) "Software FFmpeg" else hwList.joinToString(" • ")

        // 2. Measure EBU R128 Integrated Loudness & True Peak if a media file is selected
        var lufs = "—"; var lra = "—"; var peak = "—"
        var recHe = "בחר קובץ אודיו/וידאו למדידת LUFS מלאה"
        var recEn = "Select a media file to measure EBU R128 LUFS"

        if (item != null && ConverterFfmpegRuntime.isAvailable(context)) {
            val tmpIn = File(context.cacheDir, "audit_${System.currentTimeMillis()}_${item.displayName.substringAfterLast('.', "bin").take(5)}")
            try {
                context.contentResolver.openInputStream(item.uri)?.use { inp ->
                    FileOutputStream(tmpIn).use { out -> inp.copyTo(out) }
                }
                if (tmpIn.exists() && tmpIn.length() > 256L) {
                    val sess = FFmpegKit.executeWithArguments(arrayOf("-hide_banner", "-i", tmpIn.absolutePath, "-af", "ebur128=peak=true", "-f", "null", "-"))
                    val log = sess?.allLogsAsString.orEmpty()
                    val iVal = Regex("""\bI:\s*(-?[0-9.]+)\s*LUFS""").findAll(log).lastOrNull()?.groupValues?.get(1)
                    val lraVal = Regex("""\bLRA:\s*([0-9.]+)\s*LU""").findAll(log).lastOrNull()?.groupValues?.get(1)
                    val pkVal = Regex("""\bPeak:\s*(-?[0-9.]+)\s*dBFS""").findAll(log).lastOrNull()?.groupValues?.get(1)
                    if (iVal != null) {
                        lufs = "$iVal LUFS"
                        val num = iVal.toFloatOrNull() ?: -14f
                        recHe = when {
                            num < -19f -> "הקובץ חלש מדי — מומלץ מאסטרינג ל--14 LUFS"
                            num > -9.5f -> "הקובץ חזק/דחוס מאוד — סכנת עיוות בסטרימינג"
                            else -> "רמת עוצמה מאוזנת ומוכנה לשידור וסטרימינג ✓"
                        }
                        recEn = when {
                            num < -19f -> "Quiet audio — normalize to -14 LUFS recommended"
                            num > -9.5f -> "Very hot/loud mix — may clip on streaming"
                            else -> "Well-balanced loudness ready for streaming ✓"
                        }
                    }
                    if (lraVal != null) lra = "$lraVal LU"
                    if (pkVal != null) peak = "$pkVal dBFS"
                }
            } catch (_: Exception) {
                // ignore
            } finally {
                tmpIn.delete()
            }
        }

        return LoudnessAndHardwareReport(
            integratedLufs = lufs,
            loudnessRangeLu = lra,
            truePeakDbfs = peak,
            recommendationHe = recHe,
            recommendationEn = recEn,
            androidVersionLabel = androidLbl,
            hwCodecsSummary = hwSummary,
            supportsHevcHw = hevcHw,
            supportsAv1Hw = av1Hw,
            supportsVp9Hw = vp9Hw
        )
    }

    // ---------------------------------------------------------------------
    // ו. כלי וידאו←אודיו מתקדמים + כלי CapCut (Velocity Ramp, Chroma Key, Beat Montage, Titles)
    // ---------------------------------------------------------------------

    fun runVideoToAudioExtractor(
        ctrl: SonifyMediaConverterController,
        item: ConverterInputFile,
        targetFormat: ConverterAudioFormat,
        bitrateKbps: Int = 320,
        fastLosslessCopy: Boolean = false,
        normalizeLufs: Boolean = false,
        fadeOutSec: Float = 0f
    ) {
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        val outName = "${base}_AUDIO.${targetFormat.ext}"
        ctrl.launchProToolTask(outName) {
            val inFile = ctrl.copyToolUri(item.uri, "v2a_in_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת קובץ הווידאו")
            val outFile = File(ctrl.tempWorkDir, "v2a_out_${System.currentTimeMillis()}.${targetFormat.ext}")
            try {
                if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) {
                    val useWav = targetFormat == ConverterAudioFormat.WAV
                    val res = NativeAndroidMediaFallback.convertAudioToWavOrM4a(
                        inFile, outFile, useWav,
                        AudioConvertSettings(format = targetFormat, bitrateKbps = bitrateKbps),
                        item.durationMs
                    ) { f -> ctrl.reportToolProgress(0, 1, outName, f, "NATIVE", "") }
                    if (res.first && outFile.exists() && outFile.length() > 256L) {
                        val saved = ctrl.exportToolFile(outFile, outName, targetFormat.mime, false, false, targetFormat.label)
                        return@launchProToolTask Pair(saved != null, if (saved != null) "חולץ אודיו: ${saved.savedLocation}" else "שגיאה בשמירה")
                    }
                    return@launchProToolTask Pair(false, res.second)
                }

                if (!MediaTimelineExtractor.fileHasAudioTrack(inFile)) {
                    return@launchProToolTask Pair(false, "לקובץ וידאו זה אין ערוץ שמע לחילוץ")
                }

                val af = mutableListOf<String>()
                if (normalizeLufs) af.add("loudnorm=I=-14:TP=-1.5:LRA=11")
                val durSec = (item.durationMs / 1000f).coerceAtLeast(1f)
                if (fadeOutSec > 0.1f && durSec > fadeOutSec + 0.3f) {
                    val st = (durSec - fadeOutSec).coerceAtLeast(0.1f)
                    af.add("afade=t=out:st=${String.format(Locale.US, "%.2f", st)}:d=${String.format(Locale.US, "%.2f", fadeOutSec)}")
                }
                val canCopy = fastLosslessCopy && af.isEmpty() && targetFormat in setOf(ConverterAudioFormat.M4A, ConverterAudioFormat.AAC)

                fun runExtract(useCopy: Boolean): Pair<Boolean, String> {
                    val args = mutableListOf("-y", "-i", inFile.absolutePath, "-vn", "-map", "0:a:0", "-map_metadata", "0")
                    if (useCopy) {
                        args.addAll(listOf("-c:a", "copy"))
                    } else {
                        if (af.isNotEmpty()) args.addAll(listOf("-af", af.joinToString(",")))
                        val enc = ConverterFfmpegRuntime.pickBestEncoder(targetFormat.preferredEncoders, "aac")
                        args.addAll(listOf("-c:a", enc))
                        if (!targetFormat.isLossless) args.addAll(listOf("-b:a", "${bitrateKbps.coerceIn(96, 320)}k"))
                        if (targetFormat == ConverterAudioFormat.MP3) args.addAll(listOf("-id3v2_version", "3", "-write_id3v1", "1"))
                        if (targetFormat == ConverterAudioFormat.M4R) args.addAll(listOf("-f", "ipod"))
                    }
                    args.add(outFile.absolutePath)
                    return runFfmpeg(ctrl, args, item.durationMs, 0, 1, outName)
                }

                var (ok, err) = runExtract(canCopy)
                if (!ok && canCopy && !ctrl.isCancelledNow()) {
                    val fb = runExtract(false)
                    ok = fb.first; err = fb.second
                }
                if (ok && outFile.exists() && outFile.length() > 256L) {
                    val saved = ctrl.exportToolFile(outFile, outName, targetFormat.mime, false, false, "V→${targetFormat.label}")
                    Pair(saved != null, if (saved != null) "האודיו חולץ ונשמר: ${saved.savedLocation}" else "שגיאה בשמירה")
                } else Pair(false, err)
            } finally {
                inFile.delete(); outFile.delete()
            }
        }
    }

    fun runBatchVideoToAudio(
        ctrl: SonifyMediaConverterController,
        items: List<ConverterInputFile>,
        targetFormat: ConverterAudioFormat,
        bitrateKbps: Int = 256
    ) {
        if (items.isEmpty()) { ctrl.showToolBanner("בחר סרטון אחד או יותר בתור"); return }
        ctrl.launchProToolTask("מחלץ אודיו מ-${items.size} קבצים...", totalSteps = items.size) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val enc = ConverterFfmpegRuntime.pickBestEncoder(targetFormat.preferredEncoders, "aac")
            var okCount = 0
            for ((i, item) in items.withIndex()) {
                if (ctrl.isCancelledNow()) break
                val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
                val outName = "${base}_AUDIO.${targetFormat.ext}"
                val inF = ctrl.copyToolUri(item.uri, "bv2a_${i}_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}") ?: continue
                val outF = File(ctrl.tempWorkDir, "bv2a_o_${i}_${System.currentTimeMillis()}.${targetFormat.ext}")
                try {
                    val args = mutableListOf("-y", "-i", inF.absolutePath, "-vn", "-map", "0:a:0", "-map_metadata", "0", "-c:a", enc)
                    if (!targetFormat.isLossless) args.addAll(listOf("-b:a", "${bitrateKbps.coerceIn(96, 320)}k"))
                    if (targetFormat == ConverterAudioFormat.MP3) args.addAll(listOf("-id3v2_version", "3", "-write_id3v1", "1"))
                    args.add(outF.absolutePath)
                    if (runFfmpeg(ctrl, args, item.durationMs, i, items.size, outName).first && outF.exists() && outF.length() > 256L) {
                        if (ctrl.exportToolFile(outF, outName, targetFormat.mime, false, false, targetFormat.label) != null) okCount++
                    }
                } finally {
                    inF.delete(); outF.delete()
                }
            }
            Pair(okCount > 0, "חולצו $okCount/${items.size} קבצי ${targetFormat.label}!")
        }
    }

    fun runVideoSpeedRampVelocity(
        ctrl: SonifyMediaConverterController,
        item: ConverterInputFile,
        rampStyle: String // "VELOCITY_DROP", "FAST_SLOW_FAST", "CINEMA_SLOW"
    ) {
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        val outName = "${base}_RAMP.mp4"
        ctrl.launchProToolTask(outName) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val inFile = ctrl.copyToolUri(item.uri, "rmp_in_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת הווידאו")
            val outFile = File(ctrl.tempWorkDir, "rmp_out_${System.currentTimeMillis()}.mp4")
            try {
                val dur = (item.durationMs / 1000f).coerceAtLeast(3f)
                val p1 = dur * 0.30f
                val p2 = dur * 0.68f
                val (s1, s2, s3) = when (rampStyle) {
                    "FAST_SLOW_FAST" -> Triple(1.8f, 0.45f, 1.8f)
                    "CINEMA_SLOW" -> Triple(1.0f, 0.45f, 1.0f)
                    else -> Triple(1.0f, 0.40f, 1.75f) // VELOCITY_DROP
                }
                val hasAudio = MediaTimelineExtractor.fileHasAudioTrack(inFile)
                val segs = listOf(Triple(0f, p1, s1), Triple(p1, p2, s2), Triple(p2, dur, s3))
                val fc = buildString {
                    segs.forEachIndexed { i, (st, en, sp) ->
                        val stS = String.format(Locale.US, "%.3f", st)
                        val enS = String.format(Locale.US, "%.3f", en)
                        val ptsM = String.format(Locale.US, "%.4f", 1.0 / sp.toDouble())
                        append("[0:v]trim=start=$stS:end=$enS,setpts=PTS-STARTPTS,setpts=$ptsM*PTS,scale=trunc(iw/2)*2:trunc(ih/2)*2[v$i];")
                        if (hasAudio) {
                            val at = if (sp < 0.5f) "atempo=0.5,atempo=${String.format(Locale.US, "%.3f", sp / 0.5f)}" else "atempo=${String.format(Locale.US, "%.3f", sp)}"
                            append("[0:a]atrim=start=$stS:end=$enS,asetpts=PTS-STARTPTS,$at[a$i];")
                        }
                    }
                    if (hasAudio) {
                        append("[v0][a0][v1][a1][v2][a2]concat=n=3:v=1:a=1[outv][outa]")
                    } else {
                        append("[v0][v1][v2]concat=n=3:v=1:a=0[outv]")
                    }
                }
                val args = mutableListOf("-y", "-i", inFile.absolutePath, "-filter_complex", fc, "-map", "[outv]")
                if (hasAudio) args.addAll(listOf("-map", "[outa]", "-c:a", "aac", "-b:a", "192k")) else args.add("-an")
                val vEnc = ConverterFfmpegRuntime.pickBestEncoder(ConverterVideoFormat.MP4.preferredVideoEncoders, "mpeg4")
                ctrl.appendVideoEnc(args, vEnc, ConverterVideoQuality.HIGH, 0, ConverterVideoFormat.MP4)
                args.addAll(listOf("-pix_fmt", "yuv420p", "-movflags", "+faststart", outFile.absolutePath))
                val (ok, err) = runFfmpeg(ctrl, args, (item.durationMs * 1.25).toLong(), 0, 1, outName)
                if (ok && outFile.exists() && outFile.length() > 1024L) {
                    val saved = ctrl.exportToolFile(outFile, outName, "video/mp4", true, false, "RAMP MP4")
                    Pair(saved != null, if (saved != null) "אפקט Velocity נשמר: ${saved.savedLocation}" else "שגיאה בשמירה")
                } else Pair(false, err)
            } finally {
                inFile.delete(); outFile.delete()
            }
        }
    }

    fun runVideoChromaKey(
        ctrl: SonifyMediaConverterController,
        item: ConverterInputFile,
        bgPhotoUri: Uri?,
        keyColorHex: String, // "0x00FF00" or "0x0000FF"
        similarity: Float
    ) {
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        val outName = "${base}_CHROMA.mp4"
        ctrl.launchProToolTask(outName) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val inFile = ctrl.copyToolUri(item.uri, "ck_in_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת הווידאו")
            val bgFile = File(ctrl.tempWorkDir, "ck_bg_${System.currentTimeMillis()}.jpg")
            val outFile = File(ctrl.tempWorkDir, "ck_out_${System.currentTimeMillis()}.mp4")
            try {
                val tw = if (item.width in 320..1920) (item.width / 2) * 2 else 1280
                val th = if (item.height in 320..1920) (item.height / 2) * 2 else 720
                val bgBmp = if (bgPhotoUri != null) {
                    ctrl.appContext.contentResolver.openInputStream(bgPhotoUri)?.use { BitmapFactory.decodeStream(it) }
                } else null
                val renderedBg = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
                val c = Canvas(renderedBg)
                if (bgBmp != null) {
                    c.drawBitmap(bgBmp, null, RectF(0f, 0f, tw.toFloat(), th.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
                    bgBmp.recycle()
                } else {
                    val p = Paint().apply {
                        shader = android.graphics.LinearGradient(
                            0f, 0f, tw.toFloat(), th.toFloat(),
                            AndroidColor.rgb(12, 24, 52), AndroidColor.rgb(42, 14, 58),
                            android.graphics.Shader.TileMode.CLAMP
                        )
                    }
                    c.drawRect(0f, 0f, tw.toFloat(), th.toFloat(), p)
                }
                FileOutputStream(bgFile).use { renderedBg.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                renderedBg.recycle()

                val simStr = String.format(Locale.US, "%.2f", similarity.coerceIn(0.08f, 0.45f))
                val hasAudio = MediaTimelineExtractor.fileHasAudioTrack(inFile)
                val fc = "[0:v]scale=$tw:$th,chromakey=${keyColorHex}:$simStr:0.12[fg];[1:v][fg]overlay=0:0:shortest=1[outv]"
                val args = mutableListOf("-y", "-i", inFile.absolutePath, "-loop", "1", "-i", bgFile.absolutePath, "-filter_complex", fc, "-map", "[outv]")
                if (hasAudio) args.addAll(listOf("-map", "0:a:0", "-c:a", "copy")) else args.add("-an")
                val vEnc = ConverterFfmpegRuntime.pickBestEncoder(ConverterVideoFormat.MP4.preferredVideoEncoders, "mpeg4")
                ctrl.appendVideoEnc(args, vEnc, ConverterVideoQuality.HIGH, 0, ConverterVideoFormat.MP4)
                args.addAll(listOf("-pix_fmt", "yuv420p", "-movflags", "+faststart", outFile.absolutePath))
                val (ok, err) = runFfmpeg(ctrl, args, item.durationMs, 0, 1, outName)
                if (ok && outFile.exists() && outFile.length() > 1024L) {
                    val saved = ctrl.exportToolFile(outFile, outName, "video/mp4", true, false, "CHROMA MP4")
                    Pair(saved != null, if (saved != null) "מסך ירוק הוסר ונשמר: ${saved.savedLocation}" else "שגיאה בשמירה")
                } else Pair(false, err)
            } finally {
                inFile.delete(); bgFile.delete(); outFile.delete()
            }
        }
    }

    fun runQuickTimedTitleBurn(
        ctrl: SonifyMediaConverterController,
        item: ConverterInputFile,
        titleText: String,
        style: CapCutTextStyle,
        position: CapCutOverlayPosition,
        startSec: Float,
        endSec: Float
    ) {
        val total = (item.durationMs / 1000f).coerceAtLeast(1f)
        val st = startSec.coerceIn(0f, (total - 0.3f).coerceAtLeast(0f))
        val en = (if (endSec <= st + 0.2f) total else endSec).coerceIn(st + 0.2f, total)
        CapCutProjectRenderEngine.renderFullProject(
            ctrl = ctrl,
            item = item,
            cfg = CapCutProjectConfig(
                clips = listOf(CapCutClipSegment("t_0", 0f, total)),
                textOverlays = listOf(CapCutTextOverlay("t_ov", titleText, st, en, position, style)),
                exportHeightPx = if (item.height in 480..1080) item.height else 1080
            )
        )
    }

    private fun queryDisplayName(context: Context, uri: Uri): String {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "File"
    }
}
