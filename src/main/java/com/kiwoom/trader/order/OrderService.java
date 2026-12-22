package com.kiwoom.trader.order;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

import com.kiwoom.trader.client.KiwoomApiException;
import com.kiwoom.trader.client.KiwoomApiException.Reason;
import com.kiwoom.trader.client.KiwoomOrderClient;
import com.kiwoom.trader.client.KiwoomOrderClient.Fill;
import com.kiwoom.trader.order.OrderResult.Type;
import com.kiwoom.trader.strategy.Decision;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 주문을 보내고 상태를 바꾸는 유일한 곳. 규칙은 docs/spec/orders.md 에 있다.
 * 앱은 하나만 실행하므로 synchronized 로 순서를 지킨다. 주문을 보내기 전에 기록이 저장돼 있어야 해서
 * 메서드 전체를 트랜잭션으로 묶지 않는다.
 */
public class OrderService {

	private static final Logger log = LoggerFactory.getLogger(OrderService.class);
	private static final ZoneId KST = ZoneId.of("Asia/Seoul");
	private static final LocalTime OPEN = LocalTime.of(9, 0);
	private static final LocalTime CLOSE = LocalTime.of(15, 30);
	private static final int MAX_BUY_REJECTIONS = 3;
	private static final Duration SELL_RETRY_INTERVAL = Duration.ofMinutes(1);
	private static final int MISSES_TO_CANCEL = 3;
	private static final int MISSES_TO_UNKNOWN = 5;

	private final TradeOrderRepository orders;
	private final TradingSettingsRepository settings;
	private final KiwoomOrderClient client;
	private final Clock clock;
	private final Object settingsLock = new Object();

	OrderService(TradeOrderRepository orders, TradingSettingsRepository settings, KiwoomOrderClient client,
			Clock clock) {
		this.orders = orders;
		this.settings = settings;
		this.client = client;
		this.clock = clock;
	}

	/** @param price 주문 금액을 어림할 현재가 */
	public synchronized OrderResult submit(String stockCode, Decision decision, long price) {
		if (decision.type() == Decision.Type.WAIT || decision.quantity() <= 0 || price <= 0) {
			throw new IllegalArgumentException("주문할 수 없는 판단입니다: " + decision);
		}
		LocalDateTime now = now();
		boolean buy = decision.type() == Decision.Type.BUY;
		long amount = Math.multiplyExact(decision.quantity(), price);
		String blocked = whyBlocked(stockCode, buy, amount, now);
		if (blocked != null) {
			return new OrderResult(Type.BLOCKED, blocked);
		}
		TradeOrder order = orders.saveAndFlush(new TradeOrder(stockCode, decision, amount, now));
		OrderResult result = send(order, buy);
		orders.saveAndFlush(order);
		log.info("주문 {} {} {}주: {} {} (근거: {})", stockCode, decision.type(), decision.quantity(), result.type(),
				result.message(), decision.reason());
		return result;
	}

	private OrderResult send(TradeOrder order, boolean buy) {
		try {
			String orderNumber = buy ? client.buyAtMarket(order.getStockCode(), order.getQuantity())
					: client.sellAtMarket(order.getStockCode(), order.getQuantity());
			order.accept(orderNumber);
			return new OrderResult(Type.ACCEPTED, "주문번호 " + orderNumber);
		}
		catch (KiwoomApiException e) {
			if (e.getReason() == Reason.UNCONFIRMED) {
				order.markUnknown(e.getMessage());
				return new OrderResult(Type.UNKNOWN, e.getMessage());
			}
			order.reject(e.getMessage());
			return new OrderResult(Type.REJECTED, e.getMessage());
		}
		catch (RuntimeException e) {
			// 어디까지 진행됐는지 모르므로 접수됐을 수 있다고 본다
			log.error("주문 중 예상하지 못한 오류가 났습니다", e);
			order.markUnknown("예상하지 못한 오류");
			return new OrderResult(Type.UNKNOWN, "예상하지 못한 오류");
		}
	}

	private String whyBlocked(String stockCode, boolean buy, long amount, LocalDateTime now) {
		if (isStopped()) {
			return "긴급 정지 상태입니다";
		}
		if (!isMarketOpen(now)) {
			return "정규장 시간이 아닙니다";
		}
		if (hasUnfinishedOrder(stockCode)) {
			return "끝나지 않은 주문이 있습니다";
		}
		List<TradeOrder> rejected = orders
			.findByStockCodeAndOrderDateAndStatus(stockCode, now.toLocalDate(), OrderStatus.REJECTED)
			.stream()
			.filter(order -> order.isBuy() == buy)
			.toList();
		return buy ? whyBuyBlocked(rejected.size(), amount, now.toLocalDate()) : whySellBlocked(rejected, now);
	}

	/** 가진 주식을 못 파는 쪽이 더 위험하므로 횟수로 막지 않고 간격만 둔다. */
	private static String whySellBlocked(List<TradeOrder> rejected, LocalDateTime now) {
		LocalDateTime retryAfter = now.minus(SELL_RETRY_INTERVAL);
		return rejected.stream().anyMatch(order -> order.getRequestedAt().isAfter(retryAfter))
				? "매도가 거부된 지 1분이 지나지 않았습니다" : null;
	}

	private String whyBuyBlocked(int rejections, long amount, LocalDate today) {
		if (rejections >= MAX_BUY_REJECTIONS) {
			return "오늘 매수가 " + MAX_BUY_REJECTIONS + "번 거부되었습니다";
		}
		BuyLimits limits = getBuyLimits().orElse(null);
		if (limits == null) {
			return "매수 한도를 먼저 설정해 주세요";
		}
		if (amount > limits.perOrder()) {
			return "한 번의 주문 한도를 넘습니다: " + amount + "원";
		}
		long boughtToday = orders.findByOrderDate(today)
			.stream()
			.filter(TradeOrder::isBuy)
			.mapToLong(TradeOrder::amountForLimit)
			.sum();
		if (boughtToday + amount > limits.perDay()) {
			return "하루 매수 한도를 넘습니다: 오늘 " + boughtToday + "원, 이번 " + amount + "원";
		}
		return null;
	}

	private static boolean isMarketOpen(LocalDateTime now) {
		DayOfWeek day = now.getDayOfWeek();
		LocalTime time = now.toLocalTime();
		return day != DayOfWeek.SATURDAY && day != DayOfWeek.SUNDAY && !time.isBefore(OPEN) && time.isBefore(CLOSE);
	}

	public boolean hasUnfinishedOrder(String stockCode) {
		return orders.existsByStockCodeAndStatusIn(stockCode, OrderStatus.UNFINISHED);
	}

	/** 오래된 것부터 */
	public List<TradeOrder> finishedOrders(String stockCode) {
		return orders.findByStockCodeAndStatusInOrderById(stockCode, OrderStatus.FINISHED);
	}

	public boolean isStopped() {
		return currentSettings().isStopped();
	}

	/** 사용자가 아직 정하지 않았으면 비어 있다. 그동안 매수하지 않는다. */
	public Optional<BuyLimits> getBuyLimits() {
		return currentSettings().buyLimits();
	}

	/** 다음 주문부터 적용한다. */
	public void changeBuyLimits(BuyLimits limits) {
		changeSettings(current -> current.changeBuyLimits(limits, now()));
		log.info("매수 한도를 바꿨습니다: 한 번 {}원, 하루 {}원", limits.perOrder(), limits.perDay());
	}

	/** 새 주문을 막고 접수된 미체결 주문을 취소한다. */
	public void stop() {
		// 보내는 중인 주문을 기다리지 않고 먼저 막는다
		changeSettings(current -> current.changeStopped(true, now()));
		log.warn("긴급 정지했습니다");
		cancelAccepted();
	}

	/** 잔고 비교와 주문 확인을 거치도록 TradingControl.resumeAll 로 부른다. */
	public void resume() {
		changeSettings(current -> current.changeStopped(false, now()));
		log.warn("긴급 정지를 풀었습니다");
	}

	/** 주문을 보내는 동안에도 긴급 정지가 바로 적용되도록 주문과 다른 잠금을 쓴다. */
	private void changeSettings(Consumer<TradingSettings> change) {
		synchronized (settingsLock) {
			TradingSettings current = currentSettings();
			change.accept(current);
			settings.saveAndFlush(current);
		}
	}

	private TradingSettings currentSettings() {
		return settings.findById(TradingSettings.ID)
			.orElseThrow(() -> new IllegalStateException("매매 설정을 읽을 수 없습니다"));
	}

	private synchronized void cancelAccepted() {
		for (TradeOrder order : orders.findByStatusIn(OrderStatus.UNFINISHED)) {
			if (order.getOrderNumber() == null || !order.getOrderDate().equals(now().toLocalDate())) {
				log.error("주문 {}({})은 접수 여부를 알 수 없어 취소하지 못했습니다. 키움 앱에서 확인해 주세요", order.getId(),
						order.getStockCode());
				continue;
			}
			cancel(order);
		}
	}

	private void cancel(TradeOrder order) {
		try {
			client.cancelRemaining(order.getOrderNumber(), order.getStockCode());
		}
		catch (KiwoomApiException e) {
			log.error("주문 {} 취소 실패: {}", order.getOrderNumber(), e.getMessage());
			if (e.getReason() != Reason.UNCONFIRMED) {
				return;
			}
		}
		order.requestCancel();
		orders.saveAndFlush(order);
	}

	/** 앱이 꺼지기 전에 응답을 기록하지 못한 주문을 확인 대상으로 바꾼다. 켤 때 한 번 부른다. */
	synchronized void recoverInterrupted() {
		for (TradeOrder order : orders.findByStatusIn(Set.of(OrderStatus.REQUESTED))) {
			markUnknown(order, "응답을 받기 전에 앱이 꺼졌습니다");
		}
	}

	/** 조회 결과와 맞춰 볼 주문. 지난 날짜의 주문은 번호가 겹칠 수 있어 확인 대상으로 돌린다. */
	synchronized List<Long> trackableIds() {
		LocalDate today = now().toLocalDate();
		List<TradeOrder> numbered = orders.findByStatusIn(Set.of(OrderStatus.ACCEPTED, OrderStatus.UNKNOWN))
			.stream()
			.filter(order -> order.getOrderNumber() != null)
			.toList();
		numbered.stream()
			.filter(order -> !order.getOrderDate().equals(today) && order.getStatus() == OrderStatus.ACCEPTED)
			.forEach(order -> markUnknown(order, "지난 날짜의 주문이 끝나지 않았습니다"));
		return numbered.stream().filter(order -> order.getOrderDate().equals(today)).map(TradeOrder::getId).toList();
	}

	/** @param openNumbers fills 보다 먼저 조회한 미체결 주문번호 */
	synchronized void applyTracking(List<Long> ids, Set<String> openNumbers, List<Fill> fills) {
		boolean stopped = isStopped();
		for (TradeOrder order : orders.findAllById(ids)) {
			if (order.getStatus().isFinished()) {
				continue;
			}
			boolean open = openNumbers.contains(order.getOrderNumber());
			apply(order, open, fillsOf(order, fills));
			// 정지할 때 보낸 취소가 실패했을 수 있으므로 미체결로 남아 있으면 다시 취소한다
			if (stopped && open && !order.getStatus().isFinished()) {
				cancel(order);
			}
		}
	}

	private static List<Fill> fillsOf(TradeOrder order, List<Fill> fills) {
		return fills.stream()
			.filter(fill -> fill.orderNumber().equals(order.getOrderNumber())
					&& fill.stockCode().equals(order.getStockCode()))
			.toList();
	}

	private void apply(TradeOrder order, boolean open, List<Fill> fills) {
		long quantity = fills.stream().mapToLong(Fill::quantity).sum();
		if (quantity < order.getFilledQuantity()) {
			// 이미 확인한 것보다 적으면 늦게 갱신된 응답이다
			return;
		}
		if (!isConsistent(order, fills, quantity)) {
			markUnknown(order, "체결 조회 결과가 주문 수량과 맞지 않습니다");
			return;
		}
		order.recordFills(quantity, fills.stream().mapToLong(fill -> fill.price() * fill.quantity()).sum());
		if (order.getStatus() == OrderStatus.FILLED) {
			log.info("전량 체결 {} {} {}주, 평균 {}원", order.getStockCode(), order.getType(), quantity,
					order.averageFillPrice());
		}
		else if (open) {
			order.seenOpen();
		}
		else {
			int misses = order.missedOnce();
			if (order.isCancelRequested() && misses >= MISSES_TO_CANCEL) {
				order.finishCanceled();
				log.info("주문 취소 {} {}: {}주 중 {}주 체결", order.getStockCode(), order.getType(), order.getQuantity(),
						quantity);
			}
			else if (!order.isCancelRequested() && misses >= MISSES_TO_UNKNOWN) {
				markUnknown(order, "미체결 목록에 없는데 전량 체결도 아닙니다");
				return;
			}
		}
		orders.saveAndFlush(order);
	}

	private static boolean isConsistent(TradeOrder order, List<Fill> fills, long quantity) {
		if (fills.isEmpty()) {
			return true;
		}
		if (quantity > order.getQuantity() || fills.stream().anyMatch(f -> f.price() <= 0 || f.quantity() <= 0)) {
			return false;
		}
		// 취소하면 미체결 수량이 0 으로 바뀔 수 있어 합을 비교하지 않는다
		long remaining = fills.stream().mapToLong(Fill::remaining).min().orElseThrow();
		return order.isCancelRequested() || quantity + remaining == order.getQuantity();
	}

	private void markUnknown(TradeOrder order, String why) {
		if (order.getStatus() != OrderStatus.UNKNOWN) {
			log.error("주문 {}({}) 확인이 필요합니다: {}", order.getId(), order.getStockCode(), why);
		}
		order.markUnknown(why);
		orders.saveAndFlush(order);
	}

	/** 사람이 키움 앱에서 찾은 주문번호를 연결한다. 체결은 조회로 다시 확인한다. */
	public synchronized void linkOrderNumber(long orderId, String orderNumber) {
		TradeOrder order = unconfirmed(orderId);
		order.accept(orderNumber);
		orders.saveAndFlush(order);
	}

	/** 사람이 키움 앱에서 접수되지 않은 것을 확인했다. */
	public synchronized void confirmNotAccepted(long orderId) {
		TradeOrder order = unconfirmed(orderId);
		order.reject("접수되지 않은 것을 사용자가 확인함");
		orders.saveAndFlush(order);
	}

	/** 접수됐던 주문이 더 체결되지 않는 것을 사람이 확인했다. 지금까지 확인된 체결만 남긴다. */
	public synchronized void confirmClosed(long orderId) {
		TradeOrder order = orders.findById(orderId).orElseThrow();
		if (order.getStatus() != OrderStatus.UNKNOWN || order.getOrderNumber() == null) {
			throw new IllegalStateException("확인이 필요한 접수 주문만 끝낼 수 있습니다");
		}
		order.finishCanceled();
		orders.saveAndFlush(order);
	}

	private TradeOrder unconfirmed(long orderId) {
		TradeOrder order = orders.findById(orderId).orElseThrow();
		if (order.getStatus() != OrderStatus.UNKNOWN || order.getOrderNumber() != null) {
			throw new IllegalStateException("접수 여부를 모르는 주문만 정리할 수 있습니다");
		}
		return order;
	}

	private LocalDateTime now() {
		return LocalDateTime.now(clock.withZone(KST));
	}
}
