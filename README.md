# Studio

One app for all the video sections (Quotes, Reel, Kora, Bayt) plus the posting schedule (Slot: reminders, done ticks, subscriber counts and widget), all inside Studio (no other app needed). The first screen has one tile per section, and each tile shows when that section last made a video.

**Quotes**: Arabic or English quotes from famous writers and others: a built-in library (instant, no tokens) that renews itself once a week from Wikiquote (free, no key; add any writer you like), or 3 new ones from Gemini.
Photos of the person who said the quote come first (Wikidata portrait, their Wikimedia Commons category, Wikipedia), and every author photo you use is kept in the app for good.
Five looks (card, photo + text, cinematic, classic paper, dark). The person who said the quote comes first in the photo search, and you can upload your own background photo.
The live preview is the exact frame of the video. Videos have no sound, 1080p, and they're saved to Movies/Studio/Quotes.

No video has sound, except Quran recitation in Bayt. Every section has its own Gemini key (first screen → مفاتيح API).

APK: GitHub Actions → latest run → Studio-apk.

## Studio for Windows

The same Studio as a Windows program, in the `windows/` folder. It uses the same quote library, writers list and video fonts as the phone app (straight from `app/src/main/assets`), and the same looks, so a video made on the PC matches one made on the phone.

**Ready so far:** the first screen (all the tiles, and the API keys) and the whole **Quotes** section: library + Wikiquote renewal + Gemini, the author's photos first (kept on the PC for good), your own photos (button or drag & drop), the five looks + moving scenes + real Pexels clips, the exact live preview (click it to watch the motion), history, and silent 1080p videos saved to `Videos\Studio\Quotes`. Reel, Bayt, Kora and the posting schedule come next.

**Download:** GitHub Actions → *Build Windows* → latest run → **Studio-Setup** (installer) or **Studio-Windows-portable** (unzip and run `Studio.exe`). Settings and history are kept in `%APPDATA%\Studio`.
