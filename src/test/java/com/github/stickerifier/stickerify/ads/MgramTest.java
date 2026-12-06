package com.github.stickerifier.stickerify.ads;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pengrad.telegrambot.model.User;
import mockwebserver3.MockResponse;
import mockwebserver3.MockWebServer;
import mockwebserver3.junit5.StartStop;
import org.junit.jupiter.api.Test;

import java.util.Objects;

class MgramTest {

	@StartStop
	private final MockWebServer server = new MockWebServer();

	private Mgram mgram() {
		return new Mgram("secret-key", server.url("/").toString());
	}

	private static MockResponse json(int code, String body) {
		return new MockResponse.Builder().code(code).body(body).build();
	}

	@Test
	void tasksAreReadAndRequestIsAuthenticated() throws Exception {
		server.enqueue(json(200, """
				{"ok": true, "data": {"status": "tasks", "skip": false, "tasks": [
					{"id": 7, "type": "channel", "link": "https://t.me/sponsor", "button_text": "Subscribe"},
					{"id": 8, "link": "https://t.me/other_bot"}
				]}}"""));

		var tasks = mgram().tasks(new User(42L));

		assertFalse(tasks.skip());
		assertEquals(2, tasks.tasks().size());
		assertEquals("https://t.me/sponsor", tasks.tasks().getFirst().link());
		assertEquals("Subscribe", tasks.tasks().getFirst().buttonText());
		assertEquals("Join", tasks.tasks().get(1).buttonText());

		var request = server.takeRequest();
		assertEquals("/tasks", request.getTarget());
		assertEquals("Bearer secret-key", request.getHeaders().get("Authorization"));
		assertTrue(Objects.requireNonNull(request.getBody()).string(UTF_8).contains("\"user_id\":42"));
	}

	@Test
	void completedOrEmptyTasksLetTheUserThrough() {
		server.enqueue(json(200, """
				{"ok": true, "data": {"status": "completed", "skip": true, "tasks": []}}"""));
		server.enqueue(json(200, """
				{"ok": true, "data": {"status": "no_tasks", "skip": false}}"""));

		assertTrue(mgram().check(new User(42L)).skip());
		assertTrue(mgram().tasks(new User(42L)).skip());
	}

	@Test
	void failuresNeverBlockUsers() {
		server.enqueue(json(401, """
				{"ok": false, "error": {"code": "unauthorized", "message": "bad key"}}"""));
		server.enqueue(json(500, "not json"));

		assertTrue(mgram().tasks(new User(42L)).skip());
		assertTrue(mgram().tasks(new User(42L)).skip());
	}

	@Test
	void replyAdReportsWhetherItWasShown() throws Exception {
		server.enqueue(json(200, """
				{"ok": true, "data": {"shown": true, "delivery_id": "d1", "message_id": 99}}"""));
		server.enqueue(json(200, """
				{"ok": true, "data": {"shown": false, "reason": "frequency_cap"}}"""));

		assertTrue(mgram().showReplyAd(new User(42L), 5));
		assertFalse(mgram().showReplyAd(new User(42L), 6));

		var request = server.takeRequest();
		assertEquals("/reply-ads/show", request.getTarget());
		assertTrue(Objects.requireNonNull(request.getBody()).string(UTF_8).contains("\"message_id\":5"));
	}
}
