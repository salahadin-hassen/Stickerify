package com.github.stickerifier.stickerify.store;

/**
 * Thrown when the database can't be read or written.
 */
public class StoreException extends RuntimeException {

	public StoreException(Throwable cause) {
		super(cause);
	}
}
