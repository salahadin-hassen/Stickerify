package com.github.stickerifier.stickerify.bot;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.stickerifier.stickerify.billing.Monetization;
import com.github.stickerifier.stickerify.junit.ClearTempFiles;
import com.github.stickerifier.stickerify.junit.Tags;
import com.github.stickerifier.stickerify.telegram.Answer;
import com.google.gson.JsonParser;
import com.pengrad.telegrambot.TelegramBot;
import mockwebserver3.MockWebServer;
import mockwebserver3.QueueDispatcher;
import mockwebserver3.RecordedRequest;
import mockwebserver3.junit5.StartStop;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.net.URLDecoder;

@Tag(Tags.TELEGRAM_API)
@ClearTempFiles
class StickerifyTest {

	@StartStop
	private final MockWebServer server = new MockWebServer();

	@BeforeEach
	void setup() {
		((QueueDispatcher) server.getDispatcher()).setFailFast(MockResponses.SUCCESS_RESPONSE);
	}

	@Test
	void startMessage() throws Exception {
		server.enqueue(MockResponses.START_MESSAGE);

		try (var _ = runBot()) {
			var getUpdates = server.takeRequest();
			assertEquals("/api/token/getUpdates", getUpdates.getTarget());

			var sendRichMessage = server.takeRequest();
			assertEquals("/api/token/sendRichMessage", sendRichMessage.getTarget());
			assertResponseContainsMarkdownMessage(sendRichMessage, Answer.HELP);
		}
	}

	private Stickerify runBot() {
		var bot = new TelegramBot.Builder("token")
				.apiUrl(server.url("api/").toString())
				.fileApiUrl(server.url("files/").toString())
				.updateListenerSleep(500)
				.build();

		return new Stickerify(bot, Runnable::run);
	}

	private static void assertResponseContainsMarkdownMessage(RecordedRequest request, Answer answer) {
		assertResponseContainsMessage(request, answer, "markdown");
	}

	private static void assertResponseContainsHtmlMessage(RecordedRequest request) {
		assertResponseContainsMessage(request, Answer.PROCESSING, "html");
	}

	private static void assertResponseContainsMessage(RecordedRequest request, Answer answer, String messageFormat) {
		assertNotNull(request.getBody());
		var decodedBody = URLDecoder.decode(request.getBody().utf8(), UTF_8);

		var richMessageStart = decodedBody.indexOf("rich_message=");
		if (richMessageStart == -1) {
			throw new AssertionError("No rich message found in request body");
		}

		var richMessageEnd = decodedBody.indexOf("&", richMessageStart);
		richMessageEnd = richMessageEnd == -1 ? decodedBody.length() : richMessageEnd;
		var richMessageJson = decodedBody.substring(richMessageStart + "rich_message=".length(), richMessageEnd);

		var richMessage = JsonParser.parseString(richMessageJson).getAsJsonObject();
		var actualMessage = richMessage.get(messageFormat).getAsString();

		var expectedMessage = answer.getText();
		assertThat(actualMessage, containsString(expectedMessage));
	}

	@Test
	void helpMessage() throws Exception {
		server.enqueue(MockResponses.HELP_MESSAGE);

		try (var _ = runBot()) {
			var getUpdates = server.takeRequest();
			assertEquals("/api/token/getUpdates", getUpdates.getTarget());

			var sendRichMessage = server.takeRequest();
			assertEquals("/api/token/sendRichMessage", sendRichMessage.getTarget());
			assertResponseContainsMarkdownMessage(sendRichMessage, Answer.HELP);
		}
	}

	@Test
	void privacyMessage() throws Exception {
		server.enqueue(MockResponses.PRIVACY_MESSAGE);

		try (var _ = runBot()) {
			var getUpdates = server.takeRequest();
			assertEquals("/api/token/getUpdates", getUpdates.getTarget());

			var sendRichMessage = server.takeRequest();
			assertEquals("/api/token/sendRichMessage", sendRichMessage.getTarget());
			assertResponseContainsMarkdownMessage(sendRichMessage, Answer.PRIVACY_POLICY);
		}
	}

	@Test
	void supportedMessage() throws Exception {
		server.enqueue(MockResponses.SUPPORTED_MESSAGE);

		try (var _ = runBot()) {
			var getUpdates = server.takeRequest();
			assertEquals("/api/token/getUpdates", getUpdates.getTarget());

			var sendRichMessage = server.takeRequest();
			assertEquals("/api/token/sendRichMessage", sendRichMessage.getTarget());
			assertResponseContainsMarkdownMessage(sendRichMessage, Answer.SUPPORTED_FORMATS);
		}
	}

	@Test
	void fileNotSupported() throws Exception {
		server.enqueue(MockResponses.FILE_NOT_SUPPORTED);

		try (var _ = runBot()) {
			var getUpdates = server.takeRequest();
			assertEquals("/api/token/getUpdates", getUpdates.getTarget());

			var sendRichMessage = server.takeRequest();
			assertEquals("/api/token/sendRichMessage", sendRichMessage.getTarget());
			assertResponseContainsMarkdownMessage(sendRichMessage, Answer.ERROR);
		}
	}

	@Test
	void fileTooBig() throws Exception {
		server.enqueue(MockResponses.FILE_TOO_BIG);

		try (var _ = runBot()) {
			var getUpdates = server.takeRequest();
			assertEquals("/api/token/getUpdates", getUpdates.getTarget());

			var sendRichMessage = server.takeRequest();
			assertEquals("/api/token/sendRichMessage", sendRichMessage.getTarget());
			assertResponseContainsMarkdownMessage(sendRichMessage, Answer.FILE_TOO_LARGE);
		}
	}

	@Test
	void fileAlreadyValid() throws Exception {
		server.enqueue(MockResponses.ANIMATED_STICKER);
		server.enqueue(MockResponses.SUCCESS_RESPONSE);
		server.enqueue(MockResponses.fileInfo("animated_sticker.tgs"));
		server.enqueue(MockResponses.fileDownload("animated_sticker.tgs"));

		try (var _ = runBot()) {
			var getUpdates = server.takeRequest();
			assertEquals("/api/token/getUpdates", getUpdates.getTarget());

			var sendRichMessageDraft = server.takeRequest();
			assertEquals("/api/token/sendRichMessageDraft", sendRichMessageDraft.getTarget());
			assertResponseContainsHtmlMessage(sendRichMessageDraft);

			var getFile = server.takeRequest();
			assertEquals("/api/token/getFile", getFile.getTarget());
			assertNotNull(getFile.getBody());
			assertEquals("file_id=animated_sticker.tgs", getFile.getBody().utf8());

			var download = server.takeRequest();
			assertEquals("/files/token/animated_sticker.tgs", download.getTarget());

			var getMe = server.takeRequest();
			assertEquals("/api/token/getMe", getMe.getTarget());

			var sendRichMessage = server.takeRequest();
			assertEquals("/api/token/sendRichMessage", sendRichMessage.getTarget());
			assertResponseContainsMarkdownMessage(sendRichMessage, Answer.FILE_ALREADY_VALID);
		}
	}

	@Test
	void convertedPng() throws Exception {
		server.enqueue(MockResponses.PNG_FILE);
		server.enqueue(MockResponses.SUCCESS_RESPONSE);
		server.enqueue(MockResponses.fileInfo("big.png"));
		server.enqueue(MockResponses.fileDownload("big.png"));

		try (var _ = runBot()) {
			var getUpdates = server.takeRequest();
			assertEquals("/api/token/getUpdates", getUpdates.getTarget());

			var sendRichMessageDraft = server.takeRequest();
			assertEquals("/api/token/sendRichMessageDraft", sendRichMessageDraft.getTarget());
			assertResponseContainsHtmlMessage(sendRichMessageDraft);

			var getFile = server.takeRequest();
			assertEquals("/api/token/getFile", getFile.getTarget());
			assertNotNull(getFile.getBody());
			assertEquals("file_id=big.png", getFile.getBody().utf8());

			var download = server.takeRequest();
			assertEquals("/files/token/big.png", download.getTarget());

			var getMe = server.takeRequest();
			assertEquals("/api/token/getMe", getMe.getTarget());

			var sendDocument = server.takeRequest();
			assertEquals("/api/token/sendDocument", sendDocument.getTarget());

			var sendRichMessage = server.takeRequest();
			assertEquals("/api/token/sendRichMessage", sendRichMessage.getTarget());
			assertResponseContainsMarkdownMessage(sendRichMessage, Answer.FILE_READY);
		}
	}

	@Test
	void convertedWebp() throws Exception {
		server.enqueue(MockResponses.WEBP_FILE);
		server.enqueue(MockResponses.SUCCESS_RESPONSE);
		server.enqueue(MockResponses.fileInfo("static.webp"));
		server.enqueue(MockResponses.fileDownload("static.webp"));

		try (var _ = runBot()) {
			var getUpdates = server.takeRequest();
			assertEquals("/api/token/getUpdates", getUpdates.getTarget());

			var sendRichMessageDraft = server.takeRequest();
			assertEquals("/api/token/sendRichMessageDraft", sendRichMessageDraft.getTarget());
			assertResponseContainsHtmlMessage(sendRichMessageDraft);

			var getFile = server.takeRequest();
			assertEquals("/api/token/getFile", getFile.getTarget());
			assertNotNull(getFile.getBody());
			assertEquals("file_id=static.webp", getFile.getBody().utf8());

			var download = server.takeRequest();
			assertEquals("/files/token/static.webp", download.getTarget());

			var getMe = server.takeRequest();
			assertEquals("/api/token/getMe", getMe.getTarget());

			var sendDocument = server.takeRequest();
			assertEquals("/api/token/sendDocument", sendDocument.getTarget());

			var sendRichMessage = server.takeRequest();
			assertEquals("/api/token/sendRichMessage", sendRichMessage.getTarget());
			assertResponseContainsMarkdownMessage(sendRichMessage, Answer.FILE_READY);
		}
	}

	@Test
	void convertedMov() throws Exception {
		server.enqueue(MockResponses.MOV_FILE);
		server.enqueue(MockResponses.SUCCESS_RESPONSE);
		server.enqueue(MockResponses.fileInfo("long.mov"));
		server.enqueue(MockResponses.fileDownload("long.mov"));

		try (var _ = runBot()) {
			var getUpdates = server.takeRequest();
			assertEquals("/api/token/getUpdates", getUpdates.getTarget());

			var sendRichMessageDraft = server.takeRequest();
			assertEquals("/api/token/sendRichMessageDraft", sendRichMessageDraft.getTarget());
			assertResponseContainsHtmlMessage(sendRichMessageDraft);

			var getFile = server.takeRequest();
			assertEquals("/api/token/getFile", getFile.getTarget());
			assertNotNull(getFile.getBody());
			assertEquals("file_id=long.mov", getFile.getBody().utf8());

			var download = server.takeRequest();
			assertEquals("/files/token/long.mov", download.getTarget());

			var getMe = server.takeRequest();
			assertEquals("/api/token/getMe", getMe.getTarget());

			var sendDocument = server.takeRequest();
			assertEquals("/api/token/sendDocument", sendDocument.getTarget());

			var sendRichMessage = server.takeRequest();
			assertEquals("/api/token/sendRichMessage", sendRichMessage.getTarget());
			assertResponseContainsMarkdownMessage(sendRichMessage, Answer.FILE_READY);
		}
	}

	@Test
	void convertedWebm() throws Exception {
		server.enqueue(MockResponses.WEBM_FILE);
		server.enqueue(MockResponses.SUCCESS_RESPONSE);
		server.enqueue(MockResponses.fileInfo("short_low_fps.webm"));
		server.enqueue(MockResponses.fileDownload("short_low_fps.webm"));

		try (var _ = runBot()) {
			var getUpdates = server.takeRequest();
			assertEquals("/api/token/getUpdates", getUpdates.getTarget());

			var sendRichMessageDraft = server.takeRequest();
			assertEquals("/api/token/sendRichMessageDraft", sendRichMessageDraft.getTarget());
			assertResponseContainsHtmlMessage(sendRichMessageDraft);

			var getFile = server.takeRequest();
			assertEquals("/api/token/getFile", getFile.getTarget());
			assertNotNull(getFile.getBody());
			assertEquals("file_id=short_low_fps.webm", getFile.getBody().utf8());

			var download = server.takeRequest();
			assertEquals("/files/token/short_low_fps.webm", download.getTarget());

			var getMe = server.takeRequest();
			assertEquals("/api/token/getMe", getMe.getTarget());

			var sendDocument = server.takeRequest();
			assertEquals("/api/token/sendDocument", sendDocument.getTarget());

			var sendRichMessage = server.takeRequest();
			assertEquals("/api/token/sendRichMessage", sendRichMessage.getTarget());
			assertResponseContainsMarkdownMessage(sendRichMessage, Answer.FILE_READY);
		}
	}

	@Test
	void convertedGif() throws Exception {
		server.enqueue(MockResponses.GIF_FILE);
		server.enqueue(MockResponses.SUCCESS_RESPONSE);
		server.enqueue(MockResponses.fileInfo("valid.gif"));
		server.enqueue(MockResponses.fileDownload("valid.gif"));

		try (var _ = runBot()) {
			var getUpdates = server.takeRequest();
			assertEquals("/api/token/getUpdates", getUpdates.getTarget());

			var sendRichMessageDraft = server.takeRequest();
			assertEquals("/api/token/sendRichMessageDraft", sendRichMessageDraft.getTarget());
			assertResponseContainsHtmlMessage(sendRichMessageDraft);

			var getFile = server.takeRequest();
			assertEquals("/api/token/getFile", getFile.getTarget());
			assertNotNull(getFile.getBody());
			assertEquals("file_id=valid.gif", getFile.getBody().utf8());

			var download = server.takeRequest();
			assertEquals("/files/token/valid.gif", download.getTarget());

			var getMe = server.takeRequest();
			assertEquals("/api/token/getMe", getMe.getTarget());

			var sendDocument = server.takeRequest();
			assertEquals("/api/token/sendDocument", sendDocument.getTarget());

			var sendRichMessage = server.takeRequest();
			assertEquals("/api/token/sendRichMessage", sendRichMessage.getTarget());
			assertResponseContainsMarkdownMessage(sendRichMessage, Answer.FILE_READY);
		}
	}

	@Test
	void convertedLivePhoto() throws Exception {
		server.enqueue(MockResponses.LIVE_PHOTO_FILE);
		server.enqueue(MockResponses.SUCCESS_RESPONSE);
		server.enqueue(MockResponses.fileInfo("valid_live_photo"));
		server.enqueue(MockResponses.fileDownload("valid_live_photo"));

		try (var _ = runBot()) {
			var getUpdates = server.takeRequest();
			assertEquals("/api/token/getUpdates", getUpdates.getTarget());

			var sendRichMessageDraft = server.takeRequest();
			assertEquals("/api/token/sendRichMessageDraft", sendRichMessageDraft.getTarget());
			assertResponseContainsHtmlMessage(sendRichMessageDraft);

			var getFile = server.takeRequest();
			assertEquals("/api/token/getFile", getFile.getTarget());
			assertNotNull(getFile.getBody());
			assertEquals("file_id=valid_live_photo", getFile.getBody().utf8());

			var download = server.takeRequest();
			assertEquals("/files/token/valid_live_photo", download.getTarget());

			var getMe = server.takeRequest();
			assertEquals("/api/token/getMe", getMe.getTarget());

			var sendDocument = server.takeRequest();
			assertEquals("/api/token/sendDocument", sendDocument.getTarget());

			var sendRichMessage = server.takeRequest();
			assertEquals("/api/token/sendRichMessage", sendRichMessage.getTarget());
			assertResponseContainsMarkdownMessage(sendRichMessage, Answer.FILE_READY);
		}
	}

	@Test
	void documentNotSupported() throws Exception {
		server.enqueue(MockResponses.DOCUMENT);
		server.enqueue(MockResponses.SUCCESS_RESPONSE);
		server.enqueue(MockResponses.fileInfo("document.txt"));
		server.enqueue(MockResponses.fileDownload("document.txt"));

		try (var _ = runBot()) {
			var getUpdates = server.takeRequest();
			assertEquals("/api/token/getUpdates", getUpdates.getTarget());

			var sendRichMessageDraft = server.takeRequest();
			assertEquals("/api/token/sendRichMessageDraft", sendRichMessageDraft.getTarget());
			assertResponseContainsHtmlMessage(sendRichMessageDraft);

			var getFile = server.takeRequest();
			assertEquals("/api/token/getFile", getFile.getTarget());
			assertNotNull(getFile.getBody());
			assertEquals("file_id=document.txt", getFile.getBody().utf8());

			var download = server.takeRequest();
			assertEquals("/files/token/document.txt", download.getTarget());

			var sendRichMessage = server.takeRequest();
			assertEquals("/api/token/sendRichMessage", sendRichMessage.getTarget());
			assertResponseContainsMarkdownMessage(sendRichMessage, Answer.ERROR);
		}
	}

	@Test
	void stickerAddedToNewPack() throws Exception {
		server.enqueue(MockResponses.PNG_FILE);
		server.enqueue(MockResponses.SUCCESS_RESPONSE);
		server.enqueue(MockResponses.fileInfo("big.png"));
		server.enqueue(MockResponses.fileDownload("big.png"));
		server.enqueue(MockResponses.BOT_INFO);
		server.enqueue(MockResponses.STICKER_SET_NOT_FOUND);
		server.enqueue(MockResponses.SUCCESS_RESPONSE);
		server.enqueue(MockResponses.stickerSet("s123456_by_test_bot"));

		try (var _ = runBot()) {
			takeRequestsUntilDownload("big.png");

			var getMe = server.takeRequest();
			assertEquals("/api/token/getMe", getMe.getTarget());

			var addStickerToSet = server.takeRequest();
			assertEquals("/api/token/addStickerToSet", addStickerToSet.getTarget());
			assertRequestContains(addStickerToSet, "s123456_by_test_bot");

			var createNewStickerSet = server.takeRequest();
			assertEquals("/api/token/createNewStickerSet", createNewStickerSet.getTarget());
			assertRequestContains(createNewStickerSet, "s123456_by_test_bot");
			assertRequestContains(createNewStickerSet, "\"format\":\"static\"");

			assertStickerSentWithLink("s123456_by_test_bot");
		}
	}

	@Test
	void stickerAddedToExistingPack() throws Exception {
		server.enqueue(MockResponses.WEBM_FILE);
		server.enqueue(MockResponses.SUCCESS_RESPONSE);
		server.enqueue(MockResponses.fileInfo("short_low_fps.webm"));
		server.enqueue(MockResponses.fileDownload("short_low_fps.webm"));
		server.enqueue(MockResponses.BOT_INFO);
		server.enqueue(MockResponses.SUCCESS_RESPONSE);
		server.enqueue(MockResponses.stickerSet("s123456_by_test_bot"));

		try (var _ = runBot()) {
			takeRequestsUntilDownload("short_low_fps.webm");

			var getMe = server.takeRequest();
			assertEquals("/api/token/getMe", getMe.getTarget());

			var addStickerToSet = server.takeRequest();
			assertEquals("/api/token/addStickerToSet", addStickerToSet.getTarget());
			assertRequestContains(addStickerToSet, "s123456_by_test_bot");
			assertRequestContains(addStickerToSet, "\"format\":\"video\"");

			assertStickerSentWithLink("s123456_by_test_bot");
		}
	}

	@Test
	void fullPackUsesNextPack() throws Exception {
		server.enqueue(MockResponses.PNG_FILE);
		server.enqueue(MockResponses.SUCCESS_RESPONSE);
		server.enqueue(MockResponses.fileInfo("big.png"));
		server.enqueue(MockResponses.fileDownload("big.png"));
		server.enqueue(MockResponses.BOT_INFO);
		server.enqueue(MockResponses.STICKER_SET_FULL);
		server.enqueue(MockResponses.SUCCESS_RESPONSE);
		server.enqueue(MockResponses.stickerSet("s123456n2_by_test_bot"));

		try (var _ = runBot()) {
			takeRequestsUntilDownload("big.png");

			var getMe = server.takeRequest();
			assertEquals("/api/token/getMe", getMe.getTarget());

			var firstAddStickerToSet = server.takeRequest();
			assertEquals("/api/token/addStickerToSet", firstAddStickerToSet.getTarget());
			assertRequestContains(firstAddStickerToSet, "s123456_by_test_bot");

			var secondAddStickerToSet = server.takeRequest();
			assertEquals("/api/token/addStickerToSet", secondAddStickerToSet.getTarget());
			assertRequestContains(secondAddStickerToSet, "s123456n2_by_test_bot");

			assertStickerSentWithLink("s123456n2_by_test_bot");
		}
	}

	private void takeRequestsUntilDownload(String fileName) throws Exception {
		var getUpdates = server.takeRequest();
		assertEquals("/api/token/getUpdates", getUpdates.getTarget());

		var sendRichMessageDraft = server.takeRequest();
		assertEquals("/api/token/sendRichMessageDraft", sendRichMessageDraft.getTarget());

		var getFile = server.takeRequest();
		assertEquals("/api/token/getFile", getFile.getTarget());

		var download = server.takeRequest();
		assertEquals("/files/token/" + fileName, download.getTarget());
	}

	private void assertStickerSentWithLink(String packName) throws Exception {
		var getStickerSet = server.takeRequest();
		assertEquals("/api/token/getStickerSet", getStickerSet.getTarget());

		var sendSticker = server.takeRequest();
		assertEquals("/api/token/sendSticker", sendSticker.getTarget());
		assertRequestContains(sendSticker, "new_sticker");

		var sendRichMessage = server.takeRequest();
		assertEquals("/api/token/sendRichMessage", sendRichMessage.getTarget());
		assertRequestContains(sendRichMessage, "https://t.me/addstickers/" + packName);
	}

	private static void assertRequestContains(RecordedRequest request, String expected) {
		assertNotNull(request.getBody());
		var rawBody = request.getBody().string(ISO_8859_1);
		var isMultipart = rawBody.contains("Content-Disposition");
		var body = isMultipart ? rawBody : URLDecoder.decode(request.getBody().utf8(), UTF_8);
		assertThat(body, containsString(expected));
	}

	@Test
	void premiumCommandSendsInvoice() throws Exception {
		server.enqueue(MockResponses.PREMIUM_MESSAGE);

		try (var _ = runBot(monetization(5))) {
			var getUpdates = server.takeRequest();
			assertEquals("/api/token/getUpdates", getUpdates.getTarget());

			var sendInvoice = server.takeRequest();
			assertEquals("/api/token/sendInvoice", sendInvoice.getTarget());
			assertRequestContains(sendInvoice, "currency=XTR");
			assertRequestContains(sendInvoice, "payload=premium");
			assertRequestContains(sendInvoice, "\"amount\":100");
		}
	}

	@Test
	void lifetimeUserGetsNoInvoice() throws Exception {
		server.enqueue(MockResponses.PREMIUM_MESSAGE);
		var config = new Monetization.Config(5, 100, 30, null, "@support", Monetization.Config.parseUsers("123456"));

		try (var _ = runBot(new Monetization(config))) {
			server.takeRequest();

			var sendRichMessage = server.takeRequest();
			assertEquals("/api/token/sendRichMessage", sendRichMessage.getTarget());
			assertResponseContainsMarkdownMessage(sendRichMessage, Answer.PREMIUM_LIFETIME);
		}
	}

	@Test
	void validPreCheckoutIsAccepted() throws Exception {
		server.enqueue(MockResponses.preCheckoutQuery(100));

		try (var _ = runBot(monetization(5))) {
			server.takeRequest();

			var answer = server.takeRequest();
			assertEquals("/api/token/answerPreCheckoutQuery", answer.getTarget());
			assertRequestContains(answer, "ok=true");
		}
	}

	@Test
	void preCheckoutWithWrongPriceIsRejected() throws Exception {
		server.enqueue(MockResponses.preCheckoutQuery(1));

		try (var _ = runBot(monetization(5))) {
			server.takeRequest();

			var answer = server.takeRequest();
			assertEquals("/api/token/answerPreCheckoutQuery", answer.getTarget());
			assertRequestContains(answer, "ok=false");
		}
	}

	@Test
	void successfulPaymentActivatesPremium() throws Exception {
		server.enqueue(MockResponses.SUCCESSFUL_PAYMENT);
		var monetization = monetization(5);

		try (var _ = runBot(monetization)) {
			server.takeRequest();

			var sendRichMessage = server.takeRequest();
			assertEquals("/api/token/sendRichMessage", sendRichMessage.getTarget());
			assertRequestContains(sendRichMessage, "Premium");
			assertTrue(monetization.isPremium(123456));
		}
	}

	@Test
	void dailyLimitReachedSendsInvoice() throws Exception {
		server.enqueue(MockResponses.PNG_FILE);
		var monetization = monetization(1);
		monetization.recordConversion(123456);

		try (var _ = runBot(monetization)) {
			server.takeRequest();

			var sendRichMessage = server.takeRequest();
			assertEquals("/api/token/sendRichMessage", sendRichMessage.getTarget());
			assertRequestContains(sendRichMessage, "free stickers");

			var sendInvoice = server.takeRequest();
			assertEquals("/api/token/sendInvoice", sendInvoice.getTarget());
		}
	}

	private static Monetization monetization(int freeDailyLimit) {
		return new Monetization(new Monetization.Config(freeDailyLimit, 100, 30, null, "@support"));
	}

	private Stickerify runBot(Monetization monetization) {
		var bot = new TelegramBot.Builder("token")
				.apiUrl(server.url("api/").toString())
				.fileApiUrl(server.url("files/").toString())
				.updateListenerSleep(500)
				.build();

		return new Stickerify(bot, Runnable::run, monetization);
	}

	@Test
	void retryApiCall() throws Exception {
		server.enqueue(MockResponses.HELP_MESSAGE);
		server.enqueue(MockResponses.FAILURE_RESPONSE);
		server.enqueue(MockResponses.SUCCESS_RESPONSE);

		try (var _ = runBot()) {
			var getUpdates = server.takeRequest();
			assertEquals("/api/token/getUpdates", getUpdates.getTarget());

			var firstSendRichMessage = server.takeRequest();
			assertEquals("/api/token/sendRichMessage", firstSendRichMessage.getTarget());

			var secondSendRichMessage = server.takeRequest();
			assertEquals("/api/token/sendRichMessage", secondSendRichMessage.getTarget());

			assertResponseContainsMarkdownMessage(secondSendRichMessage, Answer.HELP);
		}
	}
}
