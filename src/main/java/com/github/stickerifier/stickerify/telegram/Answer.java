package com.github.stickerifier.stickerify.telegram;

/**
 * Enum class containing the text replies the bot can use.
 */
public enum Answer {

	HELP("""
			Send me the media you want to convert and I will take care of the rest.

			Based on what you send, I will answer the following:
			- the converted media, if you sent a supported file (use the **/supported** command to read the full list)
			- no file, if you sent a media already suiting Telegram's requirements
			- an error message, if you sent either an unsupported or a corrupted file
			- an informative message for any message without a file

			Every converted media is added to your own sticker pack, and I will send you the link to it.

			Commands:
			- **/premium**: unlimited stickers and no ads
			- **/supported**: the list of supported files
			- **/terms**: terms of service
			- **/paysupport**: help with payments
			"""),
	LIMIT_REACHED("""
			You have used all your **%d free stickers** for today. Come back tomorrow, or get **Premium** for unlimited stickers with no ads.
			"""),
	FREE_FOOTER("""
			Free stickers left today: **%d**. Get unlimited stickers and no ads with /premium
			"""),
	SPONSORED("""
			**Sponsored**
			%s

			Remove ads with /premium
			"""),
	PREMIUM_STATUS("""
			You have **Premium** until **%s**. Buying again adds more days to it.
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

			- Premium is a one-time payment in Telegram Stars that unlocks unlimited stickers and removes ads for the period shown at purchase. It does not renew automatically.
			- Free users can create a limited number of stickers each day.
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
			This bot is open source, check it out on [GitHub](https://github.com/Stickerifier/Stickerify).

			Looking for sticker packs? Try [MeminiCustom](https://t.me/addstickers/MeminiCustom) and [VideoMemini](https://t.me/addstickers/VideoMemini)!
			"""),
	ERROR("""
			The file conversion was unsuccessful: use the **/supported** command to read the full list of supported files.

			If you think it should have worked, please report the issue on [GitHub](https://github.com/Stickerifier/Stickerify/issues/new/choose).
			"""),
	PRIVACY_POLICY("""
			You can view our privacy policy by visiting [this link](https://stickerifier.github.io/Stickerify/PRIVACY_POLICY.html).

			If you have any questions or concerns, feel free to reach out to us at [stickerifier@gmail.com](mailto:stickerifier@gmail.com).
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

			---

			If you want to see a format added, please let us know by creating an issue on [GitHub](https://github.com/Stickerifier/Stickerify/issues/new).
			""");

	private final String text;

	Answer(String text) {
		this.text = text;
	}

	public String getText() {
		return text;
	}
}
