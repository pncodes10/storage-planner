package com.storageplanner.core;

import java.util.HashMap;
import java.util.Map;

/** Plain-language explanation and "how to act" for every recommendation. */
public final class Techniques {
    private Techniques() {}

    public static final String CACHE = "Clear app caches";
    public static final String JUNK = "Junk: thumbnails, temp, leftovers";
    public static final String EMPTY = "Empty and broken files";
    public static final String TRASH = "Empty the trash";
    public static final String DUPLICATES = "Exact duplicates";
    public static final String SENT = "WhatsApp Sent copies";
    public static final String INSTALLED_APK = "Installers already installed";
    public static final String INSTALLER_EXTRAS = "Extra installers";
    public static final String WA_BACKUP = "Old WhatsApp backups";
    public static final String TELEGRAM = "Telegram downloaded media";
    public static final String ARCHIVE = "Archive idle apps";
    public static final String SCREENSHOTS = "Lossless WebP screenshots";
    public static final String PHOTOS = "Re-encode photos (HEIC/WebP)";
    public static final String CHAT_IMAGES = "Re-encode chat images";
    public static final String VIDEOS = "Re-encode videos (HEVC)";
    public static final String MUSIC = "Music to 128 kbps Opus/AAC";
    public static final String UNINSTALL_GAMES = "Uninstall unused games";
    public static final String UNINSTALL_APPS = "Uninstall unused apps";
    public static final String BURSTS = "Burst near-duplicates";
    public static final String FAVOURITES = "Favourites in your gallery (kept)";
    public static final String BLURRY = "Possibly blurry photos";
    public static final String OLD_DOWNLOADS = "Old downloads and installers";
    public static final String OTP_SHOTS = "Screenshots of one-time codes";
    public static final String OLD_PAYMENTS = "Old payment screenshots";
    public static final String QR_STANDS = "Photos of payment QR codes";
    public static final String EXPIRED_TICKETS = "Tickets for past trips and shows";
    public static final String GREETINGS = "Greeting images from chats";
    public static final String FORWARDS = "Memes and forwards";
    public static final String REFERENCE = "Photos taken to remember something";
    public static final String PEOPLE_PROTECTED = "Photos of people (never deleted)";
    public static final String ACCIDENTAL = "Accidental shots";
    public static final String ACCIDENTAL_CLIPS = "Video clips taken by mistake";
    public static final String FORWARD_VIDEOS = "Old forwarded videos";
    public static final String PDF_TICKETS = "Past tickets and boarding passes (PDF)";
    public static final String PDF_PAYMENTS = "Old receipts and bills (PDF)";
    public static final String PDF_CODES = "Old one-time codes (PDF)";
    public static final String PDF_IMPORTANT = "Important papers (never deleted)";
    public static final String PDF_SCANS = "Scanned PDFs made smaller";
    public static final String PDF_PICTURES = "Picture-heavy PDFs made smaller";
    public static final String PDF_LARGE_READING = "Large books, manuals and brochures (PDF)";
    public static final String PDF_LARGE_OLD = "Large old PDFs from downloads and chats";
    /** Deletions the user picked while browsing pictures (recorded as Review.CHOSEN + PICKED). */
    public static final String PICKED = "Pictures you picked to delete";

    public static final class Info {
        public final String what, how;
        Info(String what, String how) { this.what = what; this.how = how; }
    }

    private static final Map<String, Info> INFO = new HashMap<String, Info>();
    static {
        put(CACHE, "Temporary files that apps rebuild automatically. Clearing them loses nothing (you stay signed in).",
            "Open each app below (tap it) > Storage > Clear cache. Android does not let one app clear another app's cache.");
        put(JUNK, "Gallery thumbnail caches, unfinished downloads, expired WhatsApp statuses, files left behind by apps you uninstalled, log files, hidden caches, "
            + "files a computer left when you copied files over, downloaded system updates, recovered fragments (LOST.DIR) and copies made by phone-transfer tools.",
            "Delete them with your file manager. Look at recovered fragments and transfer copies first; the rest loses nothing you use.");
        put(EMPTY, "Files with nothing in them, and pictures of which this phone can show nothing at all. Hidden files and files less than a day old are left alone.",
            "Delete them with your file manager.");
        put(TRASH, "Files you already deleted, still in a recycle bin: Android's, your gallery's or file manager's, or one a computer made. Android empties its own bin after 30 days.",
            "Gallery > Trash (or Recycle bin) > Empty.");
        put(DUPLICATES, "Byte-for-byte identical copies of a file that is also somewhere else on the phone. One copy is always kept (shown in each item).",
            "Delete the listed copies in your file manager. Open an item to see which copy is kept.");
        put(SENT, "Compressed copies WhatsApp made of photos you sent, while the original is still in your camera roll.",
            "Delete them from WhatsApp > Media > Sent, or with your file manager.");
        put(INSTALLED_APK, "Installer files (.apk, .xapk, .apks) of apps that are on the phone, whatever their version.",
            "Delete them from Downloads.");
        put(INSTALLER_EXTRAS, "Several installers of one app that is not on the phone. The newest version stays, the others can go.",
            "Delete them from Downloads. Open an item to see which one stays.");
        put(WA_BACKUP, "Older local chat backups. WhatsApp keeps the newest one; your Google Drive backup is separate.",
            "Delete them from WhatsApp/Databases with your file manager.");
        put(TELEGRAM, "Media Telegram downloaded for you. It stays available in Telegram's cloud and downloads again when opened.",
            "Telegram > Settings > Data and storage > Storage usage > Clear cache.");
        put(ARCHIVE, "Apps you have not opened in 60+ days. Archiving removes the app but keeps your data and its icon; tap the icon to get it back.",
            "Tap the app > Archive (Android 15+).");
        put(SCREENSHOTS, "The same pixels in a smaller file format (lossless WebP).",
            "Optional: convert with an image converter app.");
        put(PHOTOS, "Photos re-encoded to a modern format at a quality that looks identical (checked with the same SSIM/PSNR test as the study).",
            "Use Google Photos 'Storage saver' backup or a HEIC/WebP converter. Keep the originals until you have looked at the results.");
        put(CHAT_IMAGES, "Chat images re-encoded to a modern format at a quality that looks identical.",
            "Optional: convert with an image converter app.");
        put(VIDEOS, "Videos recorded in H.264 at a high bitrate. HEVC (H.265) keeps the same look at roughly half the size.",
            "Re-encode with a video converter app, or on a computer (for example HandBrake, H.265 preset), then replace the originals.");
        put(MUSIC, "Music files above 256 kbps. At 128 kbps Opus/AAC most listeners hear no difference.",
            "Re-download at standard quality from your music service, or convert the files.");
        put(UNINSTALL_GAMES, "Games you have not opened in 120+ days. Uninstalling removes the game and its downloaded data.",
            "Make sure progress is synced to your account first, then tap the game > Uninstall.");
        put(UNINSTALL_APPS, "Apps you have not opened in 120+ days. Uninstalling removes the app and its data (archiving needs Android 15).",
            "Tap the app > Uninstall. You can reinstall it later from the Play Store.");
        put(PICKED, "Pictures you selected for deletion while browsing your picture categories.",
            "Delete them in your gallery or file manager.");
        put(OTP_SHOTS, "Screenshots of one-time passwords and login codes. A code stops working within minutes.",
            "Delete them in your gallery (Screenshots).");
        put(OLD_PAYMENTS, "Screenshots of UPI and bank payment confirmations older than 3 months. Your bank statement and the payment app keep the record.",
            "Check each one, then delete it in your gallery.");
        put(QR_STANDS, "Camera photos of a shop's payment QR code, more than a week old. The payment is made, and the shop still has its code.",
            "Check each one, then delete it in your gallery.");
        put(EXPIRED_TICKETS, "Train, flight, bus and movie tickets whose date has passed.",
            "Check each one (some are needed for refunds or expense claims), then delete it.");
        put(GREETINGS, "Good-morning, festival and other greeting images received in chats more than a week ago.",
            "Delete them in WhatsApp (Settings > Storage and data > Manage storage) or your gallery.");
        put(FORWARDS, "Memes, comics, posters and other drawn or designed images received in chats or saved from the web more than a week ago (never your camera photos, screenshots or what you sent).",
            "Look through them (some may be invitations or notices you want), then delete them in your gallery, or in WhatsApp (Settings > Storage and data > Manage storage).");
        put(REFERENCE, "Photos of a sign, price tag, label, screen or notice with nobody in them, more than 2 months old: usually taken to remember something for a while. Mirage (v3) finds them.",
            "Look at each one; delete it in your gallery if you no longer need it.");
        put(PEOPLE_PROTECTED, "Photos where Mirage (v3) sees people. They are never suggested for deletion, except an identical copy, a sent copy or a worse shot of a burst; compressing is still suggested.",
            "Nothing to do: these are kept.");
        put(ACCIDENTAL, "Very dark, covered or badly shaken shots, usually taken by accident.",
            "Look at each one; delete it in your gallery if nothing is in it.");
        put(BURSTS, "Photos taken within minutes of each other that look almost identical. The better one is kept: eyes open, faces visible, sharper, better lit.",
            "Look at each one; delete the extras in your gallery if you agree.");
        put(FAVOURITES, "Pictures and videos you marked as favourites in your gallery. They never get a suggestion.",
            "Nothing to do: favourites are kept. Remove the heart or star in your gallery if one should be suggested again.");
        put(BLURRY, "Photos much softer than the rest of your photos. Some may be intentional (motion, low light, close-ups).",
            "Look at each one before deleting.");
        put(PDF_TICKETS, "PDF tickets and boarding passes for a trip or show more than a week ago (or saved over 6 months ago with no date on them).",
            "Check each one (some are needed for refunds or expense claims), then delete it.");
        put(PDF_PAYMENTS, "PDF payment receipts, bills and invoices more than 3 months old. Keep any you need for a warranty, a claim or taxes.",
            "Check each one, then delete it.");
        put(PDF_CODES, "PDFs with a one-time code in them, more than a day old. The code no longer works.",
            "Delete them.");
        put(PDF_IMPORTANT, "PDFs that read like an ID, a certificate, a mark sheet, a policy, an agreement, a medical report, a statement, a pay slip or a warranty, and PDFs that could not be opened or read. They are never suggested for deletion, except an identical copy.",
            "Nothing to do: these are kept.");
        put(PDF_SCANS, "Large PDFs made of scanned pages. Each page is saved again as a 200 dpi picture; every page is checked to look the same.",
            "Nothing to do: Clean up makes the smaller copy (NAME_sp.pdf) and moves the original to the Recycle bin.");
        put(PDF_PICTURES, "Large PDFs made mostly of pictures (magazines, brochures, photo books, scans with a text layer). Each page is saved again as a 200 dpi picture and checked to look the same; its text can no longer be selected or searched.",
            "Nothing to do: Clean up makes the smaller copy (NAME_sp.pdf) and moves the original to the Recycle bin.");
        put(PDF_LARGE_READING, "Large e-books, manuals, brochures, catalogues and course material, more than a month old. Most can be downloaded again.",
            "Check each one, then delete it.");
        put(PDF_LARGE_OLD, "Large PDFs in Downloads or chat documents, not changed for 6 months, that are not an important paper, a ticket or a receipt.",
            "Check each one, then delete it.");
        put(OLD_DOWNLOADS, "Downloads not changed for 6+ months, and installers for apps that are no longer installed.",
            "Check each one; delete what you no longer need.");
    }

    private static void put(String t, String what, String how) { INFO.put(t, new Info(what, how)); }

    public static Info info(String technique) {
        Info i = INFO.get(technique);
        if (i == null && technique != null && technique.startsWith(Rule.USER_PREFIX))
            return new Info("Files that match a rule you wrote. Nothing here is chosen for you without your confirmation.",
                "Look at each one, then delete it or re-encode it with your gallery or file manager.");
        return i != null ? i : new Info("", "");
    }
}
