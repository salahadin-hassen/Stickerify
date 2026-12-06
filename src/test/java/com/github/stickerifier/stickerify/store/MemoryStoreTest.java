package com.github.stickerifier.stickerify.store;

import org.junit.jupiter.api.BeforeEach;

class MemoryStoreTest extends StoreContract {

	private Store store = new MemoryStore();

	@BeforeEach
	void setup() {
		store = new MemoryStore();
	}

	@Override
	Store store() {
		return store;
	}
}
