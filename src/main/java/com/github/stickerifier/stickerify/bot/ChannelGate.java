package com.github.stickerifier.stickerify.bot;

import com.github.stickerifier.stickerify.ads.Mgram;
import com.pengrad.telegrambot.model.Message;
import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * State of the "join our channels to continue" step shown to free users: the files waiting for them
 * to join, who joined recently (so they aren't checked on every file), and counters for the admin panel.
 * It lives in memory: after a restart users are simply checked again.
 */
public final class ChannelGate {

	static final String CALLBACK_PREFIX = "gate:";
	static final String CHECK = CALLBACK_PREFIX + "check";
	static final String PREMIUM = CALLBACK_PREFIX + "premium";

	/** How long a successful check is trusted before checking the user's channels again. */
	private static final Duration VERIFIED_FOR = Duration.ofMinutes(30);
	private static final int MAX_PENDING = 10_000;

	private final @Nullable Mgram mgram;
	private final Map<Long, Message> pending = new ConcurrentHashMap<>();
	private final Map<Long, Instant> verified = new ConcurrentHashMap<>();
	private final AtomicInteger shown = new AtomicInteger();
	private final AtomicInteger passed = new AtomicInteger();

	/**
	 * Uses the MGRAM ad network if {@code MGRAM_API_KEY} is set.
	 */
	public ChannelGate() {
		this(Mgram.fromEnvironment());
	}

	public ChannelGate(@Nullable Mgram mgram) {
		this.mgram = mgram;
	}

	/**
	 * @return the ad network paying for sponsor channels and ads, {@code null} if not connected
	 */
	public @Nullable Mgram mgram() {
		return mgram;
	}

	/**
	 * Keeps the file the user sent, to convert it once they joined.
	 */
	void hold(long userId, Message message) {
		if (pending.size() >= MAX_PENDING) {
			pending.clear();
		}
		pending.put(userId, message);
		shown.incrementAndGet();
	}

	/**
	 * @return the file the user was asked to join for, removing it, or {@code null} if there is none
	 */
	@Nullable Message take(long userId) {
		return pending.remove(userId);
	}

	boolean isRecentlyVerified(long userId, Instant now) {
		var at = verified.get(userId);
		return at != null && at.plus(VERIFIED_FOR).isAfter(now);
	}

	void markVerified(long userId, Instant now, boolean afterGate) {
		verified.put(userId, now);
		if (afterGate) {
			passed.incrementAndGet();
		}
	}

	/**
	 * @return how many times users were asked to join since the bot started
	 */
	public int shown() {
		return shown.get();
	}

	/**
	 * @return how many times users joined and continued since the bot started
	 */
	public int passed() {
		return passed.get();
	}
}
