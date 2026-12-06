package com.github.stickerifier.stickerify.runner;

import com.github.stickerifier.stickerify.bot.Stickerify;

public class Main {
	static final Object LOCK = new Object();

	static void main() {
		try (var bot = new Stickerify()) {
			bot.applyProfile();
			bot.restorePremiumUsers();

			Runtime.getRuntime().addShutdownHook(new Thread(() -> {
				synchronized (LOCK) {
					LOCK.notifyAll();
				}
			}));

			synchronized (LOCK) {
				LOCK.wait();
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}
}
