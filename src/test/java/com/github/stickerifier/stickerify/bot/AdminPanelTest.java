package com.github.stickerifier.stickerify.bot;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import java.util.Set;
import java.util.concurrent.TimeUnit;

@Tag(Tags.TELEGRAM_API)
class AdminPanelTest {

	private static final long ADMIN = 777;
	private static final long USER = 555;

	@StartStop
	private final MockWebServer server = new MockWebServer();

	private final MemoryStore store = new MemoryStore();
	private final Monetization monetization = new Monetization(
			new Monetization.Config(5, 100, 30, null, "@support", Set.of(), Set.of(String.valueOf(ADMIN))),
			store, Clock.systemUTC());

	@BeforeEach
	void setup() {
		((QueueDispatcher) server.getDispatcher()).setFailFast(MockResponses.SUCCESS_RESPONSE);
	}

	@Test
	void adminOpensDashboard() throws Exception {
		server.enqueue(MockResponses.textMessage(ADMIN, "/admin"));

		try (var _ = runBot()) {
			server.takeRequest();

			var send = server.takeRequest();
			assertEquals("/api/token/sendMessage", send.getTarget());
			assertBody(send, "StickerSnap admin");
			assertBody(send, "admin:stats");
		}
	}

	@Test
	void adminGrantsLifetimeById() throws Exception {
		server.enqueue(MockResponses.textMessage(ADMIN, "/grant " + USER + " lifetime"));

		try (var _ = runBot()) {
			server.takeRequest();
			assertEquals("/api/token/sendMessage", server.takeRequest().getTarget());
			assertTrue(monetization.hasLifetimePremium(USER));
		}
	}

	@Test
	void adminGrantsDays() throws Exception {
		server.enqueue(MockResponses.textMessage(ADMIN, "/grant " + USER + " 7"));

		try (var _ = runBot()) {
			server.takeRequest();
			server.takeRequest();
			assertTrue(monetization.isPremium(USER));
			assertFalse(monetization.hasLifetimePremium(USER));
		}
	}

	@Test
	void adminChangesSettings() throws Exception {
		server.enqueue(MockResponses.textMessage(ADMIN, "/set limit 9"));

		try (var _ = runBot()) {
			server.takeRequest();
			var reply = takeUntil("/api/token/sendMessage");
			assertBody(reply, "9");
			assertEquals(9, monetization.config().freeDailyLimit());
			assertEquals("9", store.settings().get("limit"));
		}
	}

	@Test
	void callbackShowsStats() throws Exception {
		store.touchUser(USER, "someone", null, java.time.Instant.now());
		server.enqueue(MockResponses.callbackQuery(ADMIN, "admin:stats"));

		try (var _ = runBot()) {
			server.takeRequest();

			var answer = takeUntil("/api/token/answerCallbackQuery");
			assertNotNull(answer);
			var edit = takeUntil("/api/token/editMessageText");
			assertBody(edit, "Users");
		}
	}

	@Test
	void nonAdminCannotUseAdminCommands() throws Exception {
		server.enqueue(MockResponses.textMessage(USER, "/grant " + USER + " lifetime"));

		try (var _ = runBot()) {
			server.takeRequest();
			var reply = server.takeRequest();
			assertEquals("/api/token/sendRichMessage", reply.getTarget());
			assertFalse(monetization.isPremium(USER));
		}
	}

	@Test
	void anyoneCanSeeTheirId() throws Exception {
		server.enqueue(MockResponses.textMessage(USER, "/myid"));

		try (var _ = runBot()) {
			server.takeRequest();
			var reply = server.takeRequest();
			assertEquals("/api/token/sendRichMessage", reply.getTarget());
			assertBody(reply, String.valueOf(USER));
			assertTrue(store.user(USER).isPresent());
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
		var bot = new TelegramBot.Builder("token")
				.apiUrl(server.url("api/").toString())
				.fileApiUrl(server.url("files/").toString())
				.updateListenerSleep(500)
				.build();

		return new Stickerify(bot, Runnable::run, monetization);
	}
}
