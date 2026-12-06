package com.github.stickerifier.stickerify.bot;

import static com.github.stickerifier.stickerify.logger.StructuredLogger.FILE_ID_VALUE;
import static com.github.stickerifier.stickerify.logger.StructuredLogger.FILE_PATH_LOG_KEY;
import static com.github.stickerifier.stickerify.logger.StructuredLogger.ORIGINAL_REQUEST_LOG_KEY;
import static com.github.stickerifier.stickerify.logger.StructuredLogger.REQUEST_DETAILS_VALUE;
import static com.github.stickerifier.stickerify.telegram.Answer.ERROR;
import static com.github.stickerifier.stickerify.telegram.Answer.FILE_ALREADY_VALID;
import static com.github.stickerifier.stickerify.telegram.Answer.FILE_READY;
import static com.github.stickerifier.stickerify.telegram.Answer.FILE_TOO_LARGE;
import static com.github.stickerifier.stickerify.telegram.Answer.FREE_FOOTER;
import static com.github.stickerifier.stickerify.telegram.Answer.LIMIT_REACHED;
import static com.github.stickerifier.stickerify.telegram.Answer.MY_ID;
import static com.github.stickerifier.stickerify.telegram.Answer.PAY_SUPPORT;
import static com.github.stickerifier.stickerify.telegram.Answer.PREMIUM_ACTIVATED;
import static com.github.stickerifier.stickerify.telegram.Answer.PREMIUM_LIFETIME;
import static com.github.stickerifier.stickerify.telegram.Answer.PREMIUM_REFUNDED;
import static com.github.stickerifier.stickerify.telegram.Answer.PREMIUM_STATUS;
import static com.github.stickerifier.stickerify.telegram.Answer.SPONSORED;
import static com.github.stickerifier.stickerify.telegram.Answer.PROCESSING;
import static com.github.stickerifier.stickerify.telegram.Answer.STICKER_ADDED;
import static com.github.stickerifier.stickerify.telegram.Answer.TERMS;
import static java.util.HashSet.newHashSet;
import static java.util.concurrent.Executors.newThreadPerTaskExecutor;

import com.github.stickerifier.stickerify.billing.Monetization;
import com.github.stickerifier.stickerify.store.MemoryStore;
import com.github.stickerifier.stickerify.store.PostgresStore;
import com.github.stickerifier.stickerify.store.Store;
import com.github.stickerifier.stickerify.exception.FileOperationException;
import com.github.stickerifier.stickerify.exception.MediaException;
import com.github.stickerifier.stickerify.exception.TelegramApiException;
import com.github.stickerifier.stickerify.logger.StructuredLogger;
import com.github.stickerifier.stickerify.media.MediaHelper;
import com.github.stickerifier.stickerify.telegram.Answer;
import com.github.stickerifier.stickerify.telegram.BotProfile;
import com.github.stickerifier.stickerify.telegram.model.TelegramFile;
import com.github.stickerifier.stickerify.telegram.model.TelegramRequest;
import com.pengrad.telegrambot.ExceptionHandler;
import com.pengrad.telegrambot.TelegramBot;
import com.pengrad.telegrambot.TelegramException;
import com.pengrad.telegrambot.UpdatesListener;
import com.pengrad.telegrambot.model.CallbackQuery;
import com.pengrad.telegrambot.model.PreCheckoutQuery;
import com.pengrad.telegrambot.model.ResponseParameters;
import com.pengrad.telegrambot.model.SuccessfulPayment;
import com.pengrad.telegrambot.model.Update;
import com.pengrad.telegrambot.model.User;
import com.pengrad.telegrambot.model.stars.StarTransaction;
import com.pengrad.telegrambot.model.request.InputSticker;
import com.pengrad.telegrambot.model.request.LabeledPrice;
import com.pengrad.telegrambot.model.request.ReplyParameters;
import com.pengrad.telegrambot.model.request.richmessages.InputRichMessage;
import com.pengrad.telegrambot.request.AddStickerToSet;
import com.pengrad.telegrambot.request.AnswerPreCheckoutQuery;
import com.pengrad.telegrambot.request.BaseRequest;
import com.pengrad.telegrambot.request.CreateNewStickerSet;
import com.pengrad.telegrambot.request.GetFile;
import com.pengrad.telegrambot.request.GetMe;
import com.pengrad.telegrambot.request.GetMyDescription;
import com.pengrad.telegrambot.request.GetMyName;
import com.pengrad.telegrambot.request.GetMyShortDescription;
import com.pengrad.telegrambot.request.GetStarTransactions;
import com.pengrad.telegrambot.request.GetStickerSet;
import com.pengrad.telegrambot.request.GetUpdates;
import com.pengrad.telegrambot.request.SendDocument;
import com.pengrad.telegrambot.request.SendInvoice;
import com.pengrad.telegrambot.request.SendSticker;
import com.pengrad.telegrambot.request.SetMyCommands;
import com.pengrad.telegrambot.request.SetMyDescription;
import com.pengrad.telegrambot.request.SetMyName;
import com.pengrad.telegrambot.request.SetMyShortDescription;
import com.pengrad.telegrambot.request.richmessages.SendRichMessage;
import com.pengrad.telegrambot.request.richmessages.SendRichMessageDraft;
import com.pengrad.telegrambot.response.BaseResponse;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.annotations.WithSpan;
import org.jspecify.annotations.Nullable;
import org.slf4j.event.Level;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadFactory;

/**
 * Telegram bot to convert medias into the format required to be used as Telegram stickers.
 *
 * @author Roberto Cella
 */
public record Stickerify(TelegramBot bot, Executor executor, Monetization monetization) implements UpdatesListener, ExceptionHandler, AutoCloseable {

	private static final String PREMIUM_COMMAND = "/premium";
	private static final String PAY_SUPPORT_COMMAND = "/paysupport";
	private static final String TERMS_COMMAND = "/terms";
	private static final String MY_ID_COMMAND = "/myid";
	private static final StructuredLogger LOGGER = new StructuredLogger(Stickerify.class);
	private static final @Nullable String BOT_TOKEN = System.getenv("STICKERIFY_TOKEN");
	private static final ThreadFactory VIRTUAL_THREAD_FACTORY = Thread.ofVirtual().name("Virtual-", 0).factory();
	private static final InputRichMessage PROCESSING_MESSAGE = new InputRichMessage().html(PROCESSING.getText());
	private static final int MAX_STICKER_PACKS = 10;
	private static final String[] DEFAULT_EMOJI = {"⭐"};
	private static final String PACK_NOT_FOUND_ERROR = "STICKERSET_INVALID";
	private static final String PACK_FULL_ERROR = "STICKERS_TOO_MUCH";
	private static final String STICKER_PACK_LINK_PREFIX = "https://t.me/addstickers/";
	private static final int STAR_TRANSACTIONS_PAGE_SIZE = 100;
	private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH).withZone(ZoneOffset.UTC);

	/**
	 * Instantiate the bot processing requests with virtual threads.
	 *
	 * @see Stickerify
	 */
	public Stickerify() {
		this(new TelegramBot.Builder(BOT_TOKEN).updateListenerSleep(500).build(), newThreadPerTaskExecutor(VIRTUAL_THREAD_FACTORY), defaultMonetization());
	}

	/**
	 * Builds the monetization settings from the environment, saving data in the database at {@code DATABASE_URL} if set.
	 */
	private static Monetization defaultMonetization() {
		var config = Monetization.Config.fromEnvironment();
		var databaseUrl = System.getenv("DATABASE_URL");
		Store store;

		if (databaseUrl == null || databaseUrl.isBlank()) {
			LOGGER.at(Level.WARN).log("DATABASE_URL is not set: users, Premium and settings will be lost on restart");
			store = new MemoryStore();
		} else {
			try {
				store = PostgresStore.connect(databaseUrl);
				LOGGER.at(Level.INFO).log("Connected to the database");
			} catch (RuntimeException e) {
				LOGGER.at(Level.ERROR).setCause(e).log("Unable to connect to the database: data will be lost on restart");
				store = new MemoryStore();
			}
		}

		return new Monetization(config, store, Clock.systemUTC());
	}

	/**
	 * Instantiate the bot processing requests with an arbitrary executor, configuring payments and ads from the environment.
	 *
	 * @see Stickerify
	 */
	public Stickerify(TelegramBot bot, Executor executor) {
		this(bot, executor, new Monetization(Monetization.Config.fromEnvironment()));
	}

	/**
	 * Instantiate the bot processing requests with an arbitrary executor and monetization settings.
	 *
	 * @see Stickerify
	 */
	public Stickerify {
		bot.setUpdatesListener(this, this, new GetUpdates().timeout(50));
	}

	@Override
	public int process(List<Update> updates) {
		updates.forEach(update -> executor.execute(() -> {
			if (update.preCheckoutQuery() != null) {
				answerPreCheckout(update.preCheckoutQuery());
			} else if (update.callbackQuery() != null) {
				answerCallback(update.callbackQuery());
			} else if (update.message() != null) {
				var request = new TelegramRequest(update.message());
				ScopedValue.where(REQUEST_DETAILS_VALUE, request.toRequestDetails()).run(() -> answer(request));
			}
		}));

		return UpdatesListener.CONFIRMED_UPDATES_ALL;
	}

	/**
	 * Rebuilds the list of Premium users from the Star payments the bot received, since nothing is stored on disk.
	 */
	public void restorePremiumUsers() {
		try {
			List<StarTransaction> transactions = new ArrayList<>();

			for (int offset = 0; ; offset += STAR_TRANSACTIONS_PAGE_SIZE) {
				var page = execute(new GetStarTransactions().offset(offset).limit(STAR_TRANSACTIONS_PAGE_SIZE)).result();
				if (page == null || page.transactions().length == 0) {
					break;
				}

				transactions.addAll(List.of(page.transactions()));
				if (page.transactions().length < STAR_TRANSACTIONS_PAGE_SIZE) {
					break;
				}
			}

			var added = monetization.restore(transactions);
			LOGGER.at(Level.INFO).log("Checked {} Star transactions, {} payments were missing and have been added", transactions.size(), added);
		} catch (Exception e) {
			LOGGER.at(Level.ERROR).setCause(e).log("Unable to restore Premium users");
		}
	}

	/**
	 * Applies the public profile of the bot (name, bio, description and command menu).
	 * Each part is only updated when it differs, since Telegram rate-limits these changes.
	 */
	public void applyProfile() {
		var name = Objects.requireNonNullElse(System.getenv("BOT_NAME"), BotProfile.DEFAULT_NAME).strip();
		var description = BotProfile.description(monetization.config());

		try {
			var currentName = execute(new GetMyName()).botName();
			if (currentName == null || !name.equals(currentName.name())) {
				execute(new SetMyName().name(name));
			}

			var currentShort = execute(new GetMyShortDescription()).botShortDescription();
			if (currentShort == null || !BotProfile.SHORT_DESCRIPTION.equals(currentShort.shortDescription())) {
				execute(new SetMyShortDescription().description(BotProfile.SHORT_DESCRIPTION));
			}

			var currentDescription = execute(new GetMyDescription()).botDescription();
			if (currentDescription == null || !description.equals(currentDescription.description())) {
				execute(new SetMyDescription().description(description));
			}

			execute(new SetMyCommands(BotProfile.COMMANDS));
			LOGGER.at(Level.INFO).log("Bot profile applied");
		} catch (Exception e) {
			LOGGER.at(Level.WARN).setCause(e).log("Unable to apply the bot profile");
		}
	}

	private void answerPreCheckout(PreCheckoutQuery query) {
		var isValid = Monetization.PREMIUM_PAYLOAD.equals(query.invoicePayload())
				&& Monetization.STARS_CURRENCY.equals(query.currency())
				&& query.totalAmount() != null
				&& query.totalAmount() == monetization.config().premiumPriceStars();

		var answer = isValid
				? new AnswerPreCheckoutQuery(query.id())
				: new AnswerPreCheckoutQuery(query.id(), "This offer has changed, please send /premium again.");

		try {
			execute(answer);
		} catch (TelegramApiException e) {
			LOGGER.at(Level.ERROR).setCause(e).log("Unable to answer the pre-checkout query");
		}
	}

	private void answerPayment(TelegramRequest request, SuccessfulPayment payment) {
		var userId = request.message().from().id();
		var until = monetization.grantPremium(userId, payment.telegramPaymentChargeId(), payment.totalAmount(), monetization.now());
		LOGGER.at(Level.INFO).log("Received a payment of {} Stars", payment.totalAmount());

		if (until == null) {
			answerText(PREMIUM_LIFETIME, request);
		} else {
			answerText(PREMIUM_ACTIVATED.getText().formatted(DATE_FORMATTER.format(until)), request);
		}
	}

	private void answerRefund(TelegramRequest request) {
		var refund = request.message().refundedPayment();
		monetization.refund(request.message().from().id(), refund.telegramPaymentChargeId());
		answerText(PREMIUM_REFUNDED.getText(), request);
	}

	private void answerCallback(CallbackQuery query) {
		var panel = new AdminPanel(this);
		var data = query.data();
		if (data != null && data.startsWith(AdminPanel.CALLBACK_PREFIX) && query.from() != null && panel.isAdmin(query.from().id())) {
			panel.onCallback(query);
		}
	}

	private void answerPremium(TelegramRequest request) {
		var userId = request.message().from().id();
		if (monetization.hasLifetimePremium(userId)) {
			answerText(PREMIUM_LIFETIME, request);
			return;
		}

		var expiration = monetization.premiumExpiration(userId);
		if (expiration != null) {
			answerText(PREMIUM_STATUS.getText().formatted(DATE_FORMATTER.format(expiration)), request);
		}

		sendPremiumInvoice(request);
	}

	private void sendPremiumInvoice(TelegramRequest request) {
		var config = monetization.config();
		var description = "Unlimited stickers and no ads for " + config.premiumDays() + " days. One-time payment, it does not renew automatically.";
		var invoice = new SendInvoice(request.getChatId(), "Premium", description, Monetization.PREMIUM_PAYLOAD,
				Monetization.STARS_CURRENCY, List.of(new LabeledPrice("Premium", config.premiumPriceStars())));

		try {
			execute(invoice);
		} catch (TelegramApiException e) {
			processTelegramFailure(e, true);
		}
	}

	/**
	 * After a successful conversion, counts it towards the daily limit and shows free users how many are left, along with the sponsored message.
	 */
	private void afterConversion(TelegramRequest request) {
		var user = request.message().from();
		if (user == null) {
			return;
		}

		monetization.recordConversion(user.id());
		if (monetization.isPremium(user.id())) {
			return;
		}

		var adText = monetization.config().adText();
		if (adText != null) {
			answerText(SPONSORED.getText().formatted(adText), request);
		} else if (monetization.hasDailyLimit()) {
			answerText(FREE_FOOTER.getText().formatted(monetization.remainingToday(user.id())), request);
		}
	}

	@Override
	public void onException(TelegramException e) {
		LOGGER.at(Level.ERROR).setCause(e).log("An unexpected failure occurred");
	}

	@Override
	public void close() {
		bot.removeGetUpdatesListener();

		if (executor instanceof ExecutorService es) {
			es.close();
		}

		bot.shutdown();
	}

	@WithSpan(value = "bot.answer", kind = SpanKind.CONSUMER)
	private void answer(TelegramRequest request) {
		LOGGER.at(Level.INFO).log("Received request");

		var message = request.message();
		var file = request.getFile();

		var from = message.from();
		if (from != null) {
			try {
				monetization.identify(from.id(), from.username(), from.firstName());
			} catch (RuntimeException e) {
				LOGGER.at(Level.ERROR).setCause(e).log("Unable to save the user");
			}
		}

		var panel = new AdminPanel(this);
		if (from != null && AdminPanel.isAdminCommand(message.text()) && panel.isAdmin(from.id())) {
			panel.onCommand(message);
		} else if (message.successfulPayment() != null) {
			answerPayment(request, message.successfulPayment());
		} else if (message.refundedPayment() != null) {
			answerRefund(request);
		} else if (file == null) {
			switch (message.text()) {
				case PREMIUM_COMMAND -> answerPremium(request);
				case MY_ID_COMMAND -> answerText(MY_ID.getText().formatted(from == null ? 0 : from.id()), request);
				case PAY_SUPPORT_COMMAND -> answerText(PAY_SUPPORT.getText().formatted(monetization.config().supportContact()), request);
				case TERMS_COMMAND -> answerText(TERMS, request);
				case null, default -> answerText(request);
			}
		} else if (message.from() != null && !monetization.canConvert(message.from().id())) {
			LOGGER.at(Level.INFO).log("Daily limit reached");

			answerText(LIMIT_REACHED.getText().formatted(monetization.config().freeDailyLimit()), request);
			sendPremiumInvoice(request);
		} else {
			answerFile(request, file);
		}
	}

	@WithSpan("bot.answer_file")
	private void answerFile(TelegramRequest request, TelegramFile file) {
		if (file == TelegramFile.NOT_SUPPORTED) {
			answerText(ERROR, request);
		} else if (file.canBeDownloaded()) {
			ScopedValue.where(FILE_ID_VALUE, file.id()).run(() -> answerFile(request, file.id()));
		} else {
			LOGGER.at(Level.INFO).log("Passed-in file is too large");

			answerText(FILE_TOO_LARGE, request);
		}
	}

	private void answerFile(TelegramRequest request, String fileId) {
		Set<Path> pathsToDelete = newHashSet(2);
		var processingMessage = new SendRichMessageDraft(request.getChatId(), 1, PROCESSING_MESSAGE);

		try {
			execute(processingMessage);

			var originalFile = retrieveFile(fileId);
			pathsToDelete.add(originalFile.toPath());

			var outputFile = MediaHelper.convert(originalFile);
			if (outputFile != null) {
				pathsToDelete.add(outputFile.toPath());
			}

			var stickerFile = outputFile == null ? originalFile : outputFile;
			var packName = addToStickerPack(request, stickerFile);

			if (packName != null) {
				answerStickerAdded(request, packName);
			} else if (outputFile == null) {
				answerText(FILE_ALREADY_VALID, request);
			} else {
				var answerWithFile = new SendDocument(request.getChatId(), outputFile)
						.replyParameters(new ReplyParameters(request.getMessageId()))
						.disableContentTypeDetection(true);

				execute(answerWithFile);
				answerText(FILE_READY, request);
			}

			afterConversion(request);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} catch (Exception e) {
			processFailure(request, e);
		} finally {
			deleteTempFiles(pathsToDelete);
		}
	}

	/**
	 * Adds the sticker to a pack owned by the user who sent the request, creating the pack if it doesn't exist yet.
	 * When a pack is full, the next one ({@code ..._2}, {@code ..._3}, ...) is used.
	 *
	 * @param request the request of the user
	 * @param stickerFile a file already in sticker format
	 * @return the name of the pack the sticker was added to, or {@code null} if it could not be added
	 */
	@WithSpan("bot.add_to_sticker_pack")
	private @Nullable String addToStickerPack(TelegramRequest request, File stickerFile) {
		var user = request.message().from();
		if (user == null || Boolean.TRUE.equals(user.isBot())) {
			return null;
		}

		try {
			var me = execute(new GetMe()).user();
			if (me == null || me.username() == null) {
				LOGGER.at(Level.WARN).log("Unable to retrieve the bot username");
				return null;
			}

			var botUsername = me.username();
			var format = MediaHelper.detectStickerFormat(stickerFile);

			for (int packNumber = 1; packNumber <= MAX_STICKER_PACKS; packNumber++) {
				var packName = stickerPackName(user.id(), packNumber, botUsername);

				try {
					execute(new AddStickerToSet(user.id(), packName, new InputSticker(stickerFile, format, DEFAULT_EMOJI)));
					return packName;
				} catch (TelegramApiException e) {
					var description = String.valueOf(e.getDescription());

					if (description.contains(PACK_NOT_FOUND_ERROR)) {
						var stickers = new InputSticker[] {new InputSticker(stickerFile, format, DEFAULT_EMOJI)};
						execute(new CreateNewStickerSet(user.id(), packName, stickerPackTitle(user, packNumber), stickers));
						LOGGER.at(Level.INFO).log("Created sticker pack {}", packName);
						return packName;
					}

					if (!description.contains(PACK_FULL_ERROR)) {
						throw e;
					}
				}
			}

			LOGGER.at(Level.INFO).log("All the sticker packs of the user are full");
		} catch (TelegramApiException | MediaException | RuntimeException e) {
			LOGGER.at(Level.WARN).setCause(e).log("Unable to add the sticker to a sticker pack");
		}

		return null;
	}

	private static String stickerPackName(long userId, int packNumber, String botUsername) {
		var suffix = packNumber == 1 ? "" : "n" + packNumber;
		return "s" + userId + suffix + "_by_" + botUsername;
	}

	private static String stickerPackTitle(User user, int packNumber) {
		var firstName = user.firstName() == null ? "My" : user.firstName();
		if (firstName.length() > 40) {
			firstName = firstName.substring(0, 40);
		}

		var title = firstName.equals("My") ? "My stickers" : firstName + "'s stickers";
		return packNumber == 1 ? title : title + " " + packNumber;
	}

	private void answerStickerAdded(TelegramRequest request, String packName) {
		try {
			var stickers = execute(new GetStickerSet(packName)).stickerSet().stickers();
			var newSticker = stickers[stickers.length - 1];

			execute(new SendSticker(request.getChatId(), newSticker.fileId())
					.replyParameters(new ReplyParameters(request.getMessageId())));
		} catch (Exception e) {
			LOGGER.at(Level.WARN).setCause(e).log("Unable to send the new sticker");
		}

		answerText(STICKER_ADDED.getText().formatted(STICKER_PACK_LINK_PREFIX + packName), request);
	}

	@WithSpan("bot.download_file")
	private File retrieveFile(String fileId) throws TelegramApiException, FileOperationException {
		var file = execute(new GetFile(fileId)).file();

		try {
			var fileContent = bot.getFileContent(file);
			var downloadedFile = File.createTempFile("OriginalFile-", null);
			Files.write(downloadedFile.toPath(), fileContent);

			return downloadedFile;
		} catch (IOException e) {
			throw new FileOperationException(e);
		}
	}

	private void processFailure(TelegramRequest request, Exception e) {
		if (e instanceof TelegramApiException telegramException) {
			boolean replyToUser = processTelegramFailure(telegramException, false);
			if (!replyToUser) {
				return;
			}
		}

		LOGGER.at(Level.ERROR).setCause(e).log("Unable to process file");
		answerText(ERROR, request);
	}

	private boolean processTelegramFailure(TelegramApiException e, boolean logUnmatchedFailure) {
		boolean replyToUser = false;

		switch (e.getDescription()) {
			case "Bad Request: message to be replied not found" -> LOGGER.at(Level.INFO).log("Unable to reply to the request: the message sent has been deleted");
			case "Forbidden: bot was blocked by the user" -> LOGGER.at(Level.INFO).log("Unable to reply to the request: the user blocked the bot");
			default -> {
				if (logUnmatchedFailure) {
					LOGGER.at(Level.ERROR).setCause(e).log("Unable to reply to the request");
				}
				replyToUser = true;
			}
		}

		return replyToUser;
	}

	@WithSpan("bot.answer_text")
	private void answerText(TelegramRequest request) {
		var message = request.message();
		if (message.text() == null) {
			LOGGER.at(Level.INFO).addKeyValue(ORIGINAL_REQUEST_LOG_KEY, message).log("An unhandled message type has been received");
		}

		answerText(request.getAnswerMessage(), request);
	}

	private void answerText(Answer answer, TelegramRequest request) {
		answerText(answer.getText(), request);
	}

	private void answerText(String text, TelegramRequest request) {
		var message = new InputRichMessage().markdown(text);
		var answerWithText = new SendRichMessage(request.getChatId(), message).disableNotification(true);

		try {
			execute(answerWithText);
		} catch (TelegramApiException e) {
			processTelegramFailure(e, true);
		}
	}

	<T extends BaseRequest<T, R>, R extends BaseResponse> R execute(BaseRequest<T, R> request) throws TelegramApiException {
		var response = bot.execute(request);

		if (response.isOk()) {
			return response;
		}

		for (int retry = 1; retry <= 3 && isRetriable(response.parameters()); retry++) {
			var retryDelay = response.parameters().retryAfter();
			LOGGER.at(Level.WARN).log("The {} request failed: retrying in {} seconds", request.getMethod(), retryDelay);

			try {
				Thread.sleep(Duration.ofSeconds(retryDelay));
			} catch (InterruptedException _) {
				Thread.currentThread().interrupt();
				break;
			}

			response = bot.execute(request);

			if (response.isOk()) {
				return response;
			}
		}

		throw new TelegramApiException(request.getMethod(), response.description());
	}

	private static boolean isRetriable(@Nullable ResponseParameters parameters) {
		return parameters != null && parameters.retryAfter() != null;
	}

	private static void deleteTempFiles(Set<Path> pathsToDelete) {
		for (var path : pathsToDelete) {
			try {
				if (!Files.deleteIfExists(path)) {
					LOGGER.at(Level.INFO).addKeyValue(FILE_PATH_LOG_KEY, path).log("Unable to delete temp file");
				}
			} catch (IOException e) {
				LOGGER.at(Level.ERROR).setCause(e).addKeyValue(FILE_PATH_LOG_KEY, path).log("An error occurred trying to delete temp file");
			}
		}
	}
}
