# Store listing kit

## English
**Short:** Video meetings with chat and screen sharing. Join with a room code.

**Full:** Meet-P is a simple online meeting app. Enter your name and a room code to talk, see each other, chat and share your screen with people on Android or in the browser. Rooms hold up to 8 people by default. No account, ads or analytics. English and Persian, light and dark themes. Mute, hide or report participants.

## فارسی
**کوتاه:** جلسه‌ی تصویری با چت و اشتراک صفحه؛ ورود با کد اتاق.

**کامل:** Meet-P برنامه‌ای ساده برای جلسه‌ی آنلاین است. نام و کد اتاق را وارد کنید و با کاربران اندروید یا مرورگر صحبت، تصویر، چت و اشتراک صفحه داشته باشید. هر اتاق به‌طور پیش‌فرض تا ۸ نفر ظرفیت دارد. بدون حساب کاربری، تبلیغ و ابزار تحلیلی. فارسی و انگلیسی، پوسته‌ی روشن و تیره. امکان بی‌صدا کردن، پنهان کردن و گزارش دادن افراد.

## Graphics checklist
- [ ] Icon 512x512 PNG
- [ ] Feature graphic 1024x500
- [ ] Phone screenshots (at least 2): join, grid with video, chat, screen share, Persian RTL
- [ ] No real people's faces or names without permission

## Play Data safety (draft, verify against the current form)
| Data | Collected | Shared with third parties | Purpose | Note |
|---|---|---|---|---|
| Name (display name) | Yes | No | App functionality | Logged by server |
| Messages (in-app chat) | Yes, ephemeral | No | App functionality | Not stored |
| Audio, video, screen | Yes, ephemeral | No | App functionality | Only while enabled |
| Room code (other identifiers) | Yes | No | App functionality | Logged by server |

Encrypted in transit: yes (release build). Account creation: none. Deletion requests: support email.

## Foreground service declarations
- **microphone:** keeps the user's voice in an ongoing call after they leave the app. Started by the mic button; stopped by turning the mic off or leaving.
- **camera:** keeps sending the user's video in an ongoing call. Started by the camera button.
- **mediaProjection:** shares the screen with the room after the system consent dialog. Stopped from the app or the system.

Play may require a short video showing each of these flows.
