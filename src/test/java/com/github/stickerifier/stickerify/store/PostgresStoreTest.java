package com.github.stickerifier.stickerify.store;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.sql.DriverManager;
import java.util.Properties;

/**
 * Runs the store checks on a real PostgreSQL database, when {@code TEST_DATABASE_URL} points to a disposable one.
 */
@EnabledIfEnvironmentVariable(named = "TEST_DATABASE_URL", matches = ".+")
class PostgresStoreTest extends StoreContract {

	private Store store;

	@BeforeEach
	void setup() throws Exception {
		var url = java.util.Objects.requireNonNull(System.getenv("TEST_DATABASE_URL"));
		var properties = new Properties();
		try (var connection = DriverManager.getConnection(PostgresStore.toJdbcUrl(url, properties), properties);
			 var statement = connection.createStatement()) {
			statement.execute("DROP TABLE IF EXISTS users, daily_usage, premium, payments, settings");
		}
		store = PostgresStore.connect(url);
	}

	@Override
	Store store() {
		return store;
	}

	@Test
	void neonUrlIsConverted() {
		var properties = new Properties();
		var jdbc = PostgresStore.toJdbcUrl("postgresql://neondb_owner:p%40ss@ep-cool-1.eu-central-1.aws.neon.tech/neondb?sslmode=require&channel_binding=require", properties);

		assertEquals("jdbc:postgresql://ep-cool-1.eu-central-1.aws.neon.tech/neondb?sslmode=require", jdbc);
		assertEquals("neondb_owner", properties.getProperty("user"));
		assertEquals("p@ss", properties.getProperty("password"));
	}
}
