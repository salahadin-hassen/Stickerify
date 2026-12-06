package com.github.stickerifier.stickerify.ads;

import com.github.stickerifier.stickerify.logger.StructuredLogger;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pengrad.telegrambot.model.User;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import org.jspecify.annotations.Nullable;
import org.slf4j.event.Level;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Client of the MGRAM ad network (https://mgram.biz), which pays the bot owner for every user who joins a
 * sponsor channel ("tasks") and for every ad impression ("reply ads", sent by MGRAM itself from the bot).
 * <p>
 * Every failure is treated as "no ads", so a problem on MGRAM's side never stops users from making stickers.
 */
public final class Mgram {

	public static final String DEFAULT_BASE_URL = "https://api.mgram.biz";

	private static final StructuredLogger LOGGER = new StructuredLogger(Mgram.class);
	private static final MediaType JSON = MediaType.get("application/json");
	private static final Gson GSON = new Gson();

	private final OkHttpClient http;
	private final String baseUrl;
	private final String apiKey;

	public Mgram(String apiKey) {
		this(apiKey, DEFAULT_BASE_URL);
	}

	public Mgram(String apiKey, String baseUrl) {
		this.apiKey = apiKey;
		this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
		this.http = new OkHttpClient.Builder()
				.callTimeout(Duration.ofSeconds(6))
				.build();
	}

	/**
	 * @return the client configured by {@code MGRAM_API_KEY}, or {@code null} if it isn't set
	 */
	public static @Nullable Mgram fromEnvironment() {
		var key = System.getenv("MGRAM_API_KEY");
		return key == null || key.isBlank() ? null : new Mgram(key.strip());
	}

	/**
	 * A sponsor channel or bot the user can join, paid by MGRAM once they do.
	 */
	public record Task(long id, String link, String buttonText) {}

	/**
	 * @param skip whether the user can continue without joining anything
	 * @param tasks what to join
	 */
	public record Tasks(boolean skip, List<Task> tasks) {
		public static final Tasks NONE = new Tasks(true, List.of());
	}

	/**
	 * Asks for the sponsor tasks to show to the user.
	 */
	public Tasks tasks(User user) {
		return readTasks(post("/tasks", userFields(user)));
	}

	/**
	 * Checks whether the user completed their tasks, after they tapped Check &amp; Continue.
	 */
	public Tasks check(User user) {
		var body = new JsonObject();
		body.addProperty("user_id", user.id());
		if (user.languageCode() != null) {
			body.addProperty("language_code", user.languageCode());
		}
		return readTasks(post("/tasks/check", body));
	}

	/**
	 * Asks MGRAM to send an ad to the user, as a reply to their message.
	 *
	 * @return whether an ad was sent
	 */
	public boolean showReplyAd(User user, int messageId) {
		var body = userFields(user);
		body.addProperty("message_id", messageId);

		var data = post("/reply-ads/show", body);
		if (data == null) {
			return false;
		}

		var shown = bool(data, "shown");
		if (!shown) {
			LOGGER.at(Level.DEBUG).log("MGRAM showed no ad: {}", string(data, "reason"));
		}
		return shown;
	}

	private static JsonObject userFields(User user) {
		var body = new JsonObject();
		body.addProperty("user_id", user.id());
		if (user.languageCode() != null) {
			body.addProperty("language_code", user.languageCode());
		}
		body.addProperty("is_premium", Boolean.TRUE.equals(user.isPremium()));
		if (user.firstName() != null) {
			body.addProperty("first_name", user.firstName());
		}
		if (user.username() != null) {
			body.addProperty("username", user.username());
		}
		return body;
	}

	private static Tasks readTasks(@Nullable JsonObject data) {
		if (data == null) {
			return Tasks.NONE;
		}

		var tasks = new ArrayList<Task>();
		if (data.get("tasks") instanceof JsonArray array) {
			for (JsonElement element : array) {
				if (element instanceof JsonObject task && !string(task, "link").isEmpty()) {
					var buttonText = string(task, "button_text");
					tasks.add(new Task(task.has("id") ? task.get("id").getAsLong() : 0, string(task, "link"),
							buttonText.isEmpty() ? "Join" : buttonText));
				}
			}
		}

		var skip = bool(data, "skip") || !"tasks".equals(string(data, "status")) || tasks.isEmpty();
		return skip ? new Tasks(true, List.of()) : new Tasks(false, List.copyOf(tasks));
	}

	/**
	 * @return the {@code data} of a successful response, {@code null} on any failure
	 */
	private @Nullable JsonObject post(String path, JsonObject body) {
		var request = new Request.Builder()
				.url(baseUrl + path)
				.header("Authorization", "Bearer " + apiKey)
				.post(RequestBody.create(GSON.toJson(body), JSON))
				.build();

		try (var response = http.newCall(request).execute()) {
			var text = response.body().string();
			var json = GSON.fromJson(text, JsonObject.class);
			if (!response.isSuccessful() || json == null || !bool(json, "ok")) {
				LOGGER.at(Level.WARN).log("MGRAM {} failed with HTTP {}: {}", path, response.code(), text.length() > 300 ? text.substring(0, 300) : text);
				return null;
			}
			return json.get("data") instanceof JsonObject data ? data : new JsonObject();
		} catch (IOException | RuntimeException e) {
			LOGGER.at(Level.WARN).setCause(e).log("MGRAM {} could not be reached", path);
			return null;
		}
	}

	private static boolean bool(JsonObject object, String name) {
		var value = object.get(name);
		return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean() && value.getAsBoolean();
	}

	private static String string(JsonObject object, String name) {
		var value = object.get(name);
		return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
	}
}
