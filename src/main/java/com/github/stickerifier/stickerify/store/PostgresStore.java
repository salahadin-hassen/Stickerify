package com.github.stickerifier.stickerify.store;

import org.jspecify.annotations.Nullable;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.locks.ReentrantLock;

/**
 * A {@link Store} in PostgreSQL, such as a free Neon database.
 * <p>
 * A single connection is shared and reopened when it breaks: the bot's traffic is small,
 * and Neon pauses idle databases, closing their connections.
 */
public final class PostgresStore implements Store {

	private static final String SCHEMA = """
			CREATE TABLE IF NOT EXISTS users (
				id BIGINT PRIMARY KEY,
				username TEXT,
				first_name TEXT,
				first_seen TIMESTAMPTZ NOT NULL,
				last_seen TIMESTAMPTZ NOT NULL,
				stickers INT NOT NULL DEFAULT 0
			);
			CREATE TABLE IF NOT EXISTS daily_usage (
				user_id BIGINT NOT NULL,
				day DATE NOT NULL,
				count INT NOT NULL,
				PRIMARY KEY (user_id, day)
			);
			CREATE TABLE IF NOT EXISTS premium (
				user_id BIGINT PRIMARY KEY,
				until TIMESTAMPTZ,
				source TEXT NOT NULL
			);
			CREATE TABLE IF NOT EXISTS payments (
				charge_id TEXT PRIMARY KEY,
				user_id BIGINT NOT NULL,
				amount INT NOT NULL,
				paid_at TIMESTAMPTZ NOT NULL,
				refunded BOOLEAN NOT NULL DEFAULT FALSE
			);
			ALTER TABLE payments ADD COLUMN IF NOT EXISTS days INT NOT NULL DEFAULT 30;
			CREATE TABLE IF NOT EXISTS settings (
				key TEXT PRIMARY KEY,
				value TEXT NOT NULL
			);
			""";

	private final String jdbcUrl;
	private final Properties properties;
	private final ReentrantLock lock = new ReentrantLock();
	private @Nullable Connection connection;

	private PostgresStore(String jdbcUrl, Properties properties) {
		this.jdbcUrl = jdbcUrl;
		this.properties = properties;
	}

	/**
	 * Connects to the database and creates the tables if needed.
	 *
	 * @param databaseUrl a URL like {@code postgresql://user:password@host/db?sslmode=require}, as Neon gives it,
	 * or a JDBC URL starting with {@code jdbc:postgresql://}
	 * @return the store
	 * @throws StoreException if the database can't be reached
	 */
	public static PostgresStore connect(String databaseUrl) {
		var properties = new Properties();
		var jdbcUrl = toJdbcUrl(databaseUrl, properties);
		var store = new PostgresStore(jdbcUrl, properties);
		store.run(connection -> {
			try (var statement = connection.createStatement()) {
				statement.execute(SCHEMA);
			}
			return 0;
		});
		return store;
	}

	static String toJdbcUrl(String databaseUrl, Properties properties) {
		var url = databaseUrl.strip();
		if (url.startsWith("jdbc:")) {
			return url;
		}

		var uri = URI.create(url);
		var userInfo = uri.getRawUserInfo();
		if (userInfo != null) {
			var parts = userInfo.split(":", 2);
			properties.setProperty("user", decode(parts[0]));
			if (parts.length > 1) {
				properties.setProperty("password", decode(parts[1]));
			}
		}

		var query = new StringBuilder();
		if (uri.getRawQuery() != null) {
			for (var parameter : uri.getRawQuery().split("&")) {
				// channel_binding is a libpq option the JDBC driver doesn't take
				if (!parameter.isEmpty() && !parameter.startsWith("channel_binding=")) {
					query.append(query.isEmpty() ? "?" : "&").append(parameter);
				}
			}
		}

		var port = uri.getPort() == -1 ? "" : ":" + uri.getPort();
		return "jdbc:postgresql://" + uri.getHost() + port + uri.getRawPath() + query;
	}

	private static String decode(String value) {
		return URLDecoder.decode(value, StandardCharsets.UTF_8);
	}

	@Override
	public void touchUser(long userId, @Nullable String username, @Nullable String firstName, Instant now) {
		update("""
				INSERT INTO users (id, username, first_name, first_seen, last_seen) VALUES (?, ?, ?, ?, ?)
				ON CONFLICT (id) DO UPDATE SET username = EXCLUDED.username, first_name = EXCLUDED.first_name, last_seen = EXCLUDED.last_seen
				""", userId, username, firstName, time(now), time(now));
	}

	@Override
	public int usage(long userId, LocalDate day) {
		return query("SELECT count FROM daily_usage WHERE user_id = ? AND day = ?",
				rs -> rs.next() ? rs.getInt(1) : 0, userId, day);
	}

	@Override
	public void addUsage(long userId, LocalDate day) {
		update("""
				INSERT INTO daily_usage (user_id, day, count) VALUES (?, ?, 1)
				ON CONFLICT (user_id, day) DO UPDATE SET count = daily_usage.count + 1
				""", userId, day);
		update("UPDATE users SET stickers = stickers + 1 WHERE id = ?", userId);
	}

	@Override
	public Optional<Grant> premium(long userId) {
		return query("SELECT until, source FROM premium WHERE user_id = ?",
				rs -> rs.next() ? Optional.of(new Grant(instant(rs, 1), text(rs, 2))) : Optional.empty(), userId);
	}

	@Override
	public void savePremium(long userId, @Nullable Instant until, String source) {
		update("""
				INSERT INTO premium (user_id, until, source) VALUES (?, ?, ?)
				ON CONFLICT (user_id) DO UPDATE SET until = EXCLUDED.until, source = EXCLUDED.source
				""", userId, until == null ? NULL_TIME : time(until), source);
	}

	@Override
	public void deletePremium(long userId) {
		update("DELETE FROM premium WHERE user_id = ?", userId);
	}

	@Override
	public boolean savePayment(String chargeId, long userId, int amount, int days, Instant paidAt) {
		return update("""
				INSERT INTO payments (charge_id, user_id, amount, days, paid_at) VALUES (?, ?, ?, ?, ?)
				ON CONFLICT (charge_id) DO NOTHING
				""", chargeId, userId, amount, days, time(paidAt)) > 0;
	}

	@Override
	public int refundPayment(String chargeId) {
		return query("UPDATE payments SET refunded = TRUE WHERE charge_id = ? AND NOT refunded RETURNING days",
				rs -> rs.next() ? rs.getInt(1) : 0, chargeId);
	}

	@Override
	public Map<String, String> settings() {
		return query("SELECT key, value FROM settings", rs -> {
			var settings = new HashMap<String, String>();
			while (rs.next()) {
				settings.put(text(rs, 1), text(rs, 2));
			}
			return Map.copyOf(settings);
		});
	}

	@Override
	public void saveSetting(String key, @Nullable String value) {
		if (value == null) {
			update("DELETE FROM settings WHERE key = ?", key);
		} else {
			update("""
					INSERT INTO settings (key, value) VALUES (?, ?)
					ON CONFLICT (key) DO UPDATE SET value = EXCLUDED.value
					""", key, value);
		}
	}

	@Override
	public Stats stats(LocalDate today, Instant now) {
		var dayStart = time(today.atStartOfDay(ZoneOffset.UTC).toInstant());
		var weekAgo = time(now.minus(Duration.ofDays(7)));
		var monthAgo = time(now.minus(Duration.ofDays(30)));
		var weekStart = today.minusDays(6);

		return query("""
				SELECT
					(SELECT COUNT(*) FROM users),
					(SELECT COUNT(*) FROM users WHERE first_seen >= ?),
					(SELECT COUNT(*) FROM users WHERE first_seen > ?),
					(SELECT COUNT(DISTINCT user_id) FROM daily_usage WHERE day = ?),
					(SELECT COUNT(DISTINCT user_id) FROM daily_usage WHERE day >= ?),
					(SELECT COALESCE(SUM(count), 0) FROM daily_usage WHERE day = ?),
					(SELECT COALESCE(SUM(count), 0) FROM daily_usage WHERE day >= ?),
					(SELECT COALESCE(SUM(stickers), 0) FROM users),
					(SELECT COUNT(*) FROM premium WHERE until > ?),
					(SELECT COUNT(*) FROM premium WHERE until IS NULL),
					(SELECT COUNT(*) FROM payments WHERE NOT refunded),
					(SELECT COUNT(*) FROM payments WHERE refunded),
					(SELECT COALESCE(SUM(amount), 0) FROM payments WHERE NOT refunded),
					(SELECT COALESCE(SUM(amount), 0) FROM payments WHERE NOT refunded AND paid_at > ?)
				""", rs -> {
			rs.next();
			return new Stats(rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getInt(4), rs.getInt(5),
					rs.getInt(6), rs.getInt(7), rs.getInt(8), rs.getInt(9), rs.getInt(10),
					rs.getInt(11), rs.getInt(12), rs.getInt(13), rs.getInt(14));
		}, dayStart, weekAgo, today, weekStart, today, weekStart, time(now), monthAgo);
	}

	@Override
	public Optional<UserInfo> user(long userId) {
		return query("SELECT id, username, first_name, first_seen, last_seen, stickers FROM users WHERE id = ?",
				rs -> rs.next() ? Optional.of(userInfo(rs)) : Optional.empty(), userId);
	}

	@Override
	public List<UserInfo> recentUsers(int limit) {
		return query("SELECT id, username, first_name, first_seen, last_seen, stickers FROM users ORDER BY last_seen DESC LIMIT ?",
				rs -> {
					var users = new ArrayList<UserInfo>();
					while (rs.next()) {
						users.add(userInfo(rs));
					}
					return users;
				}, limit);
	}

	@Override
	public List<PremiumInfo> premiumUsers(Instant now) {
		return query("""
				SELECT p.user_id, u.username, p.until, p.source FROM premium p LEFT JOIN users u ON u.id = p.user_id
				WHERE p.until IS NULL OR p.until > ? ORDER BY p.until NULLS FIRST
				""", rs -> {
			var premium = new ArrayList<PremiumInfo>();
			while (rs.next()) {
				premium.add(new PremiumInfo(rs.getLong(1), rs.getString(2), instant(rs, 3), text(rs, 4)));
			}
			return premium;
		}, time(now));
	}

	@Override
	public List<PaymentInfo> recentPayments(int limit) {
		return query("""
				SELECT p.charge_id, p.user_id, u.username, p.amount, p.days, p.paid_at, p.refunded
				FROM payments p LEFT JOIN users u ON u.id = p.user_id ORDER BY p.paid_at DESC LIMIT ?
				""", rs -> {
			var payments = new ArrayList<PaymentInfo>();
			while (rs.next()) {
				var paidAt = instant(rs, 6);
				payments.add(new PaymentInfo(text(rs, 1), rs.getLong(2), rs.getString(3), rs.getInt(4), rs.getInt(5),
						paidAt == null ? Instant.EPOCH : paidAt, rs.getBoolean(7)));
			}
			return payments;
		}, limit);
	}

	@Override
	public List<Long> allUserIds() {
		return query("SELECT id FROM users", rs -> {
			var ids = new ArrayList<Long>();
			while (rs.next()) {
				ids.add(rs.getLong(1));
			}
			return ids;
		});
	}

	private static UserInfo userInfo(ResultSet rs) throws SQLException {
		var firstSeen = instant(rs, 4);
		var lastSeen = instant(rs, 5);
		return new UserInfo(rs.getLong(1), rs.getString(2), rs.getString(3),
				firstSeen == null ? Instant.EPOCH : firstSeen, lastSeen == null ? Instant.EPOCH : lastSeen, rs.getInt(6));
	}

	private static String text(ResultSet rs, int column) throws SQLException {
		var value = rs.getString(column);
		return value == null ? "" : value;
	}

	private static OffsetDateTime time(Instant instant) {
		return instant.atOffset(ZoneOffset.UTC);
	}

	private static @Nullable Instant instant(ResultSet rs, int column) throws SQLException {
		var value = rs.getObject(column, OffsetDateTime.class);
		return value == null ? null : value.toInstant();
	}

	/** Marks a {@code NULL} timestamp parameter. */
	private static final Object NULL_TIME = new Object();

	private int update(String sql, @Nullable Object... parameters) {
		return run(connection -> {
			try (var statement = connection.prepareStatement(sql)) {
				bind(statement, parameters);
				return statement.executeUpdate();
			}
		});
	}

	private <T> T query(String sql, ResultReader<T> reader, @Nullable Object... parameters) {
		return run(connection -> {
			try (var statement = connection.prepareStatement(sql)) {
				bind(statement, parameters);
				try (var rs = statement.executeQuery()) {
					return reader.read(rs);
				}
			}
		});
	}

	private static void bind(PreparedStatement statement, @Nullable Object... parameters) throws SQLException {
		for (int i = 0; i < parameters.length; i++) {
			var parameter = parameters[i];
			if (parameter == NULL_TIME) {
				statement.setNull(i + 1, Types.TIMESTAMP_WITH_TIMEZONE);
			} else {
				statement.setObject(i + 1, parameter);
			}
		}
	}

	private <T> T run(SqlWork<T> work) {
		lock.lock();
		try {
			try {
				return work.run(connection());
			} catch (SQLException e) {
				// the connection may have been closed by the server: retry once on a fresh one
				closeQuietly();
				return work.run(connection());
			}
		} catch (SQLException e) {
			closeQuietly();
			throw new StoreException(e);
		} finally {
			lock.unlock();
		}
	}

	private Connection connection() throws SQLException {
		var current = connection;
		if (current == null || current.isClosed() || !current.isValid(5)) {
			closeQuietly();
			current = DriverManager.getConnection(jdbcUrl, properties);
			connection = current;
		}
		return current;
	}

	private void closeQuietly() {
		var current = connection;
		connection = null;
		if (current != null) {
			try {
				current.close();
			} catch (SQLException _) {
				// already broken
			}
		}
	}

	@FunctionalInterface
	private interface SqlWork<T> {
		T run(Connection connection) throws SQLException;
	}

	@FunctionalInterface
	private interface ResultReader<T> {
		T read(ResultSet rs) throws SQLException;
	}
}
