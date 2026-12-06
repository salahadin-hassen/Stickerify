package com.github.stickerifier.stickerify.telegram;

/**
 * Enum class containing the text replies the bot can use.
 */
public enum Answer {

	HELP("""
			**StickerSnap** turns your media into Telegram stickers ✨

			**How it works**
			1. Send me a photo, video, GIF or sticker
			2. I convert it and add it to your own sticker pack
			3. Open the pack link and tap **Add Stickers**: new stickers show up there automatically

			**Commands**
			- **/premium**: unlimited stickers and no ads
			- **/supported**: the list of supported files
			- **/terms**: terms of service
			- **/privacy**: privacy policy
			- **/paysupport**: help with payments
			"""),
	LIMIT_REACHED("""
			You have used all your **%d free stickers** for today. Come back tomorrow, or get **Premium** for unlimited stickers with no ads.
			"""),
	FREE_FOOTER("""
			Free stickers left today: **%d**. Get unlimited stickers and no ads with /premium
			"""),
	PREMIUM_STATUS("""
			You have **Premium** until **%s**. Buying again adds more days to it.
			"""),
	MY_ID("""
			Your Telegram ID is `%d`
			"""),
	PREMIUM_LIFETIME("""
			You have **lifetime Premium**: unlimited stickers and no ads. Enjoy!
			"""),
	PREMIUM_ACTIVATED("""
			Thank you for your support! **Premium** is active until **%s**: unlimited stickers and no ads.
			"""),
	PREMIUM_REFUNDED("""
			Your payment was refunded and the Premium days it bought were removed.
			"""),
	PAY_SUPPORT("""
			For problems with a payment or to ask for a refund, contact %s and include the date of the payment.

			Refunds are issued in Telegram Stars to the account that paid.
			"""),
	TERMS("""
			**Terms of service**

			- Premium is a one-time payment in Telegram Stars, monthly or yearly, that unlocks unlimited stickers, removes ads and skips joining channels for the period shown at purchase. It does not renew automatically.
			- Free users can create a limited number of stickers each day, see sponsored messages, and may be asked to join sponsor channels before a sticker is made.
			- Only send media you have the right to use. Stickers are added to packs owned by your Telegram account.
			- The service is provided as is and may change or stop at any time. For payment issues use /paysupport.
			"""),
	FILE_READY("""
			Your sticker file is ready!

			Head to [Stickers bot](https://t.me/Stickers) to create a new sticker.
			"""),
	STICKER_ADDED("""
			Done! Your sticker was added to [your sticker pack](%s).

			Open the link and tap **Add Stickers** to use it. New stickers can take a few minutes to show up in apps where the pack is already added.
			"""),
	FILE_ALREADY_VALID("""
			The media you sent was already suitable to be a Telegram sticker.
			Send it to [Stickers bot](https://t.me/Stickers) to add it as a new sticker.
			"""),
	FILE_TOO_LARGE("""
			The file can't be converted because Telegram bots can't handle files larger than 20 MB at the moment: please send a smaller one.
			"""),
	ABOUT("""
			Send me a photo, video or GIF and I will turn it into a sticker ✨

			Use **/help** to see how it works.

			StickerSnap is built on the open-source [Stickerify](https://github.com/Stickerifier/Stickerify) project.
			"""),
	ERROR("""
			Sorry, I couldn't convert that file. Use **/supported** to see which files work, or try a different one.
			"""),
	PRIVACY_POLICY("""
			**Privacy policy**

			- The files you send are downloaded only to convert them, and deleted right after.
			- Converted stickers are stored by Telegram in sticker packs owned by your account. You can delete them anytime through @Stickers.
			- The bot stores your Telegram ID, username and first name, how many stickers you made and your Premium status, to apply the daily limit and Premium. Technical logs with your user ID are kept by the hosting provider.
			- When you're asked to join sponsor channels, the bot only checks whether you are a member of them.
			- Payments are handled entirely by Telegram: the bot never sees your card or bank details.
			- Your data is never sold. To show free users sponsor channels and ads, your Telegram ID, first name, username and language are shared with our ad partner MGRAM (mgram.biz), which also sends some of those ads through the bot. Premium users see no ads and nothing is shared for them.
			"""),
	PROCESSING("""
			<tg-thinking>Processing file...</tg-thinking>
			"""),
	SUPPORTED_FORMATS("""
			| Type     | Supported formats                                              |
			|:---------|:---------------------------------------------------------------|
			| images   | png, jpg, static webp, tiff, ico, svg, psd                     |
			| videos   | gif, mov, avi, mp4, webm, m4v, mkv, animated webp, live photos |
			| stickers | static, video, animated                                        |

			""");

	private final String text;

	Answer(String text) {
		this.text = text;
	}

	public String getText() {
		return text;
	}
}
