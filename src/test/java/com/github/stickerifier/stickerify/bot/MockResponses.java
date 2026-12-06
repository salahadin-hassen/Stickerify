package com.github.stickerifier.stickerify.bot;

import com.github.stickerifier.stickerify.ResourceHelper;
import mockwebserver3.MockResponse;
import okio.Buffer;
import okio.Okio;

public final class MockResponses {

	static final MockResponse SUCCESS_RESPONSE = new MockResponse.Builder().body("""
			{
				ok: true
			}
			""").build();

	static final MockResponse FAILURE_RESPONSE = new MockResponse.Builder().body("""
			{
				ok: false,
				error_code: 429,
				description: "Too Many Requests: retry after 3",
				parameters: {
					retry_after: 3
				}
			}
			""").build();

	static final MockResponse START_MESSAGE = new MockResponse.Builder().body("""
			{
				ok: true,
				result: [
					{
						update_id: 1,
						message: {
							message_id: 1,
							from: {
								id: 123456
							},
							chat: {
								id: 1
							},
							text: "/start"
						}
					}
				]
			}
			""").build();

	static final MockResponse HELP_MESSAGE = new MockResponse.Builder().body("""
			{
				ok: true,
				result: [
					{
						update_id: 1,
						message: {
							message_id: 1,
							from: {
								id: 123456
							},
							chat: {
								id: 1
							},
							text: "/help"
						}
					}
				]
			}
			""").build();

	static final MockResponse PRIVACY_MESSAGE = new MockResponse.Builder().body("""
			{
				ok: true,
				result: [
					{
						update_id: 1,
						message: {
							message_id: 1,
							from: {
								id: 123456
							},
							chat: {
								id: 1
							},
							text: "/privacy"
						}
					}
				]
			}
			""").build();

	static final MockResponse SUPPORTED_MESSAGE = new MockResponse.Builder().body("""
			{
				ok: true,
				result: [
					{
						update_id: 1,
						message: {
							message_id: 1,
							from: {
								id: 123456
							},
							chat: {
								id: 1
							},
							text: "/supported"
						}
					}
				]
			}
			""").build();

	static final MockResponse FILE_NOT_SUPPORTED = new MockResponse.Builder().body("""
			{
				ok: true,
				result: [
					{
						update_id: 1,
						message: {
							message_id: 1,
							from: {
								id: 123456
							},
							chat: {
								id: 1
							},
							audio: {
								file_id: "audio.mp3"
							}
						}
					}
				]
			}
			""").build();

	static final MockResponse FILE_TOO_BIG = new MockResponse.Builder().body("""
			{
				ok: true,
				result: [
					{
						update_id: 1,
						message: {
							message_id: 1,
							from: {
								id: 123456
							},
							chat: {
								id: 1
							},
							video: {
								file_id: "video.mp4",
								file_size: 100000000
							}
						}
					}
				]
			}
			""").build();

	static final MockResponse ANIMATED_STICKER = new MockResponse.Builder().body("""
			{
				ok: true,
				result: [
					{
						update_id: 1,
						message: {
							message_id: 1,
							from: {
								id: 123456
							},
							chat: {
								id: 1
							},
							sticker: {
								file_id: "animated_sticker.tgs",
								file_size: 64000
							}
						}
					}
				]
			}
			""").build();

	static final MockResponse PNG_FILE = new MockResponse.Builder().body("""
			{
				ok: true,
				result: [
					{
						update_id: 1,
						message: {
							message_id: 1,
							from: {
								id: 123456
							},
							chat: {
								id: 1
							},
							photo: [
								{
									file_id: "big.png",
									file_size: 200000
								}
							]
						}
					}
				]
			}
			""").build();

	static final MockResponse WEBP_FILE = new MockResponse.Builder().body("""
			{
				ok: true,
				result: [
					{
						update_id: 1,
						message: {
							message_id: 1,
							from: {
								id: 123456
							},
							chat: {
								id: 1
							},
							photo: [
								{
									file_id: "static.webp",
									file_size: 200000
								}
							]
						}
					}
				]
			}
			""").build();

	static final MockResponse MOV_FILE = new MockResponse.Builder().body("""
			{
				ok: true,
				result: [
					{
						update_id: 1,
						message: {
							message_id: 1,
							from: {
								id: 123456
							},
							chat: {
								id: 1
							},
							video: {
								file_id: "long.mov",
								file_size: 200000
							}
						}
					}
				]
			}
			""").build();

	static final MockResponse WEBM_FILE = new MockResponse.Builder().body("""
			{
				ok: true,
				result: [
					{
						update_id: 1,
						message: {
							message_id: 1,
							from: {
								id: 123456
							},
							chat: {
								id: 1
							},
							video: {
								file_id: "short_low_fps.webm",
								file_size: 200000
							}
						}
					}
				]
			}
			""").build();

	static final MockResponse GIF_FILE = new MockResponse.Builder().body("""
			{
				ok: true,
				result: [
					{
						update_id: 1,
						message: {
							message_id: 1,
							from: {
								id: 123456
							},
							chat: {
								id: 1
							},
							document: {
								file_id: "valid.gif",
								file_size: 200000
							}
						}
					}
				]
			}
			""").build();

	static final MockResponse LIVE_PHOTO_FILE = new MockResponse.Builder().body("""
			{
				ok: true,
				result: [
					{
						update_id: 1,
						message: {
							message_id: 1,
							from: {
								id: 123456
							},
							chat: {
								id: 1
							},
							photo: [
								{
									file_id: "first_frame",
									file_size: 200000
								}
							],
							live_photo: {
								file_id: "valid_live_photo",
								file_size: 200000,
								photo: [
									{
										file_id: "first_frame",
										file_size: 200000
									}
								]
							}
						}
					}
				]
			}
			""").build();

	static final MockResponse DOCUMENT = new MockResponse.Builder().body("""
			{
				ok: true,
				result: [
					{
						update_id: 1,
						message: {
							message_id: 1,
							from: {
								id: 123456
							},
							chat: {
								id: 1
							},
							document: {
								file_id: "document.txt",
								file_size: 200000
							}
						}
					}
				]
			}
			""").build();

	static final MockResponse BOT_INFO = new MockResponse.Builder().body("""
			{
				ok: true,
				result: {
					id: 42,
					is_bot: true,
					first_name: "Stickerify",
					username: "test_bot"
				}
			}
			""").build();

	static final MockResponse STICKER_SET_NOT_FOUND = new MockResponse.Builder().body("""
			{
				ok: false,
				error_code: 400,
				description: "Bad Request: STICKERSET_INVALID"
			}
			""").build();

	static final MockResponse STICKER_SET_FULL = new MockResponse.Builder().body("""
			{
				ok: false,
				error_code: 400,
				description: "Bad Request: STICKERS_TOO_MUCH"
			}
			""").build();

	static MockResponse stickerSet(String name) {
		return new MockResponse.Builder().body("""
				{
					ok: true,
					result: {
						name: "%s",
						title: "My stickers",
						sticker_type: "regular",
						stickers: [
							{
								file_id: "old_sticker",
								file_unique_id: "old"
							},
							{
								file_id: "new_sticker",
								file_unique_id: "new"
							}
						]
					}
				}
				""".formatted(name)).build();
	}

	static final MockResponse PREMIUM_MESSAGE = new MockResponse.Builder().body("""
			{
				ok: true,
				result: [
					{
						update_id: 1,
						message: {
							message_id: 1,
							from: {
								id: 123456
							},
							chat: {
								id: 1
							},
							text: "/premium"
						}
					}
				]
			}
			""").build();

	static MockResponse preCheckoutQuery(int amount) {
		return preCheckoutQuery(amount, "premium");
	}

	static MockResponse chatMember(String status) {
		return new MockResponse.Builder().body("""
				{
					ok: true,
					result: {
						status: "%s",
						user: {
							id: 123456
						}
					}
				}
				""".formatted(status)).build();
	}

	static MockResponse preCheckoutQuery(int amount, String payload) {
		return new MockResponse.Builder().body("""
				{
					ok: true,
					result: [
						{
							update_id: 1,
							pre_checkout_query: {
								id: "query-1",
								from: {
									id: 123456
								},
								currency: "XTR",
								total_amount: %d,
								invoice_payload: "%s"
							}
						}
					]
				}
				""".formatted(amount, payload)).build();
	}

	static final MockResponse SUCCESSFUL_PAYMENT = new MockResponse.Builder().body("""
			{
				ok: true,
				result: [
					{
						update_id: 1,
						message: {
							message_id: 1,
							from: {
								id: 123456
							},
							chat: {
								id: 1
							},
							successful_payment: {
								currency: "XTR",
								total_amount: 100,
								invoice_payload: "premium",
								telegram_payment_charge_id: "charge-1",
								provider_payment_charge_id: ""
							}
						}
					}
				]
			}
			""").build();

	static MockResponse textMessage(long userId, String text) {
		return new MockResponse.Builder().body("""
				{
					ok: true,
					result: [
						{
							update_id: 1,
							message: {
								message_id: 1,
								from: {
									id: %d,
									first_name: "Tester"
								},
								chat: {
									id: %d
								},
								text: "%s"
							}
						}
					]
				}
				""".formatted(userId, userId, text)).build();
	}

	static MockResponse callbackQuery(long userId, String data) {
		return new MockResponse.Builder().body("""
				{
					ok: true,
					result: [
						{
							update_id: 1,
							callback_query: {
								id: "cb",
								from: {
									id: %d
								},
								chat_instance: "x",
								data: "%s",
								message: {
									message_id: 7,
									date: 1,
									chat: {
										id: %d
									},
									text: "menu"
								}
							}
						}
					]
				}
				""".formatted(userId, data, userId)).build();
	}

	static MockResponse fileInfo(String fileName) {
		return new MockResponse.Builder().body("""
				{
					ok: true,
					result: {
						file_id: "%1$s",
						file_path: "%1$s"
					}
				}
				""".formatted(fileName)).build();
	}

	static MockResponse fileDownload(String fileName) throws Exception {
		var file = ResourceHelper.loadResource(fileName);
		try (var buffer = new Buffer(); var source = Okio.source(file)) {
			buffer.writeAll(source);
			return new MockResponse.Builder().body(buffer).build();
		}
	}

	private MockResponses() {
		throw new UnsupportedOperationException();
	}
}
