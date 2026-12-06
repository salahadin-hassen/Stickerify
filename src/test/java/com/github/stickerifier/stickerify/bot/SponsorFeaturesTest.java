package com.github.stickerifier.stickerify.bot;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.stickerifier.stickerify.billing.Monetization;
import com.github.stickerifier.stickerify.junit.Tags;
import com.github.stickerifier.stickerify.store.MemoryStore;
import com.pengrad.telegrambot.TelegramBot;
import mockwebserver3.MockWebServer;
import mockwebserver3.QueueDispatcher;
import mockwebserver3.RecordedRequest;
import mockwebserver3.junit5.StartStop;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.net.URLDecoder;
import java.time.Clock;
import java.util.concurrent.TimeUnit;

/**
 * The join-channels step, the monthly/yearly plan choice and the picture ad.
 */
@Tag(Tags.TELEGRAM_API)
class SponsorFeaturesTest {

	private static final long USER = 123456;

	@StartStop
	private final MockWebServer server = new MockWebServer();

	private final MemoryStore store = new MemoryStore();
	private final Monetization monetization = new Monetization(
			new Monetization.Config(5, 100, 30, 600, null, null, null, "@support",
					java.util.List.of(new Monetization.Channel("@sponsor", "https://t.me/sponsor")),
					java.util.Set.of(), java.util.Set.of()),
			store, Clock.systemUTC());

	@BeforeEach
	void setup() {
		((QueueDispatcher) server.getDispatcher()).setFailFast(MockResponses.SUCCESS_RESPONSE);
	}

	@Test
	void freeUserIsAskedToJoinBeforeConverting() throws Exception {
		server.enqueue(MockResponses.PNG_FILE);
		server.enqueue(MockResponses.chatMember("left"));

		try (var _ = runBot()) {
			server.takeRequest();

			var check = server.takeRequest();
			assertEquals("/api/token/getChatMember", check.getTarget());
			assertBody(check, "@sponsor");

			var gate = server.takeRequest();
			assertEquals("/api/token/sendMessage", gate.getTarget());
			assertBody(gate, "Join Channel");
			assertBody(gate, "https://t.me/sponsor");
			assertBody(gate, "gate:check");
			assertBody(gate, "Remove Ads 100 ⭐/mo - 600 ⭐/yr");
			assertBody(gate, "almost ready");
		}
	}

	@Test
	void checkingWithoutJoiningShowsAnAlert() throws Exception {
		server.enqueue(MockResponses.callbackQuery(USER, "gate:check"));
		server.enqueue(MockResponses.chatMember("left"));

		try (var _ = runBot()) {
			server.takeRequest();
			server.takeRequest();

			var answer = server.takeRequest();
			assertEquals("/api/token/answerCallbackQuery", answer.getTarget());
			assertBody(answer, "show_alert=true");
		}
	}

	@Test
	void joiningLetsTheUserContinue() throws Exception {
		server.enqueue(MockResponses.callbackQuery(USER, "gate:check"));
		server.enqueue(MockResponses.chatMember("member"));

		try (var _ = runBot()) {
			server.takeRequest();
			server.takeRequest();

			var answer = server.takeRequest();
			assertEquals("/api/token/answerCallbackQuery", answer.getTarget());
			assertThat(URLDecoder.decode(java.util.Objects.requireNonNull(answer.getBody()).utf8(), UTF_8), not(containsString("show_alert")));

			var edit = takeUntil("/api/token/editMessageText");
			assertBody(edit, "Thanks for joining");
		}
	}

	@Test
	void premiumUserSkipsTheChannels() throws Exception {
		monetization.grantDays(USER, 30);
		server.enqueue(MockResponses.PNG_FILE);

		try (var _ = runBot()) {
			server.takeRequest();

			var next = server.takeRequest();
			assertTrue(!"/api/token/getChatMember".equals(next.getTarget()), "Premium users must not be checked");
		}
	}

	@Test
	void premiumOffersBothPlans() throws Exception {
		server.enqueue(MockResponses.PREMIUM_MESSAGE);

		try (var _ = runBot()) {
			server.takeRequest();

			var offer = server.takeRequest();
			assertEquals("/api/token/sendMessage", offer.getTarget());
			assertBody(offer, "buy:premium");
			assertBody(offer, "buy:premium_year");
			assertBody(offer, "save 50%");
		}
	}

	@Test
	void yearlyButtonSendsYearlyInvoice() throws Exception {
		server.enqueue(MockResponses.callbackQuery(USER, "buy:premium_year"));

		try (var _ = runBot()) {
			server.takeRequest();

			var invoice = takeUntil("/api/token/sendInvoice");
			assertBody(invoice, "payload=premium_year");
			assertBody(invoice, "\"amount\":600");
		}
	}

	@Test
	void yearlyPaymentIsAcceptedAtTheYearlyPrice() throws Exception {
		server.enqueue(MockResponses.preCheckoutQuery(600, "premium_year"));

		try (var _ = runBot()) {
			server.takeRequest();

			var answer = server.takeRequest();
			assertEquals("/api/token/answerPreCheckoutQuery", answer.getTarget());
			assertBody(answer, "ok=true");
		}
	}

	@Test
	void yearlyPaymentAtTheMonthlyPriceIsRejected() throws Exception {
		server.enqueue(MockResponses.preCheckoutQuery(100, "premium_year"));

		try (var _ = runBot()) {
			server.takeRequest();

			var answer = server.takeRequest();
			assertBody(answer, "ok=false");
		}
	}

	@Test
	void pictureAdHasLinkAndRemoveAdsButtons() throws Exception {
		monetization.updateSetting(Monetization.Setting.AD, "Best channel <here>");
		monetization.updateSetting(Monetization.Setting.AD_PHOTO, "photo-id");
		monetization.updateSetting(Monetization.Setting.AD_BUTTON, "Open | https://t.me/shop");

		try (var bot = runBot()) {
			bot.sendAd(USER);

			var photo = takeUntil("/api/token/sendPhoto");
			assertBody(photo, "photo-id");
			assertBody(photo, "Best channel &lt;here&gt;");
			assertBody(photo, "https://t.me/shop");
			assertBody(photo, "gate:premium");
		}
	}

	@Test
	void adNetworkChannelsAreAddedToTheJoinStep() throws Exception {
		var network = new MockWebServer();
		network.start();
		try {
			network.enqueue(new mockwebserver3.MockResponse.Builder().body("""
					{"ok": true, "data": {"status": "tasks", "skip": false, "tasks": [
						{"id": 1, "link": "https://t.me/paid_sponsor", "button_text": "Join"}]}}""").build());
			server.enqueue(MockResponses.PNG_FILE);
			server.enqueue(MockResponses.chatMember("member"));

			var gate = new ChannelGate(new com.github.stickerifier.stickerify.ads.Mgram("key", network.url("/").toString()));
			try (var _ = runBot(gate)) {
				server.takeRequest();
				server.takeRequest();

				var message = takeUntil("/api/token/sendMessage");
				assertBody(message, "1. 📢 Join Channel · Join");
				assertBody(message, "https://t.me/paid_sponsor");
				assertEquals("/tasks", network.takeRequest().getTarget());
			}
		} finally {
			network.close();
		}
	}

	private RecordedRequest takeUntil(String target) throws InterruptedException {
		for (int i = 0; i < 10; i++) {
			var request = server.takeRequest(5, TimeUnit.SECONDS);
			if (request == null) {
				break;
			}
			if (target.equals(request.getTarget())) {
				return request;
			}
		}
		throw new AssertionError("No request to " + target);
	}

	private static void assertBody(RecordedRequest request, String expected) {
		assertNotNull(request.getBody());
		assertThat(URLDecoder.decode(request.getBody().utf8(), UTF_8), containsString(expected));
	}

	private Stickerify runBot() {
		return runBot(new ChannelGate(null));
	}

	private Stickerify runBot(ChannelGate gate) {
		var bot = new TelegramBot.Builder("token")
				.apiUrl(server.url("api/").toString())
				.fileApiUrl(server.url("files/").toString())
				.updateListenerSleep(500)
				.build();

		return new Stickerify(bot, Runnable::run, monetization, gate);
	}
}
