package com.kiwoom.trader.order;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import com.kiwoom.trader.TestcontainersConfiguration;
import com.kiwoom.trader.client.KiwoomApiException;
import com.kiwoom.trader.client.KiwoomApiException.Reason;
import com.kiwoom.trader.client.KiwoomOrderClient;
import com.kiwoom.trader.client.KiwoomOrderClient.Fill;
import com.kiwoom.trader.order.OrderResult.Type;
import com.kiwoom.trader.strategy.Decision;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 실제 MySQL 에 저장하고, 키움 클라이언트는 가짜를 쓴다. 주문마다 저장이 확정되는지 보려고 테스트 트랜잭션을 끈다. */
@DataJpaTest
@Import(TestcontainersConfiguration.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class OrderServiceTests {

	private static final String STOCK = "000001";

	@Autowired
	private TradeOrderRepository orders;
	@Autowired
	private TradingSwitchRepository switches;

	private final KiwoomOrderClient client = mock(KiwoomOrderClient.class);
	private final TestClock clock = new TestClock("2026-12-22T01:00:00Z");
	private OrderService service;
	private OrderTracker tracker;

	@BeforeEach
	void startRunning() {
		orders.deleteAll();
		service = new OrderService(orders, switches, client, new OrderLimits(1_000_000, 1_500_000), clock);
		tracker = new OrderTracker(service, client);
		service.resume();
		when(client.buyAtMarket(any(), anyLong())).thenReturn("0000001");
		when(client.sellAtMarket(any(), anyLong())).thenReturn("0000002");
	}

	@Test
	@DisplayName("접수되면 ACCEPTED일 뿐이고 체결 수량은 0이다")
	void acceptedIsNotFilled() {
		when(client.buyAtMarket(STOCK, 10)).thenAnswer(call -> {
			assertThat(only().getStatus()).as("보내기 전에 저장돼 있어야 한다").isEqualTo(OrderStatus.REQUESTED);
			return "0000001";
		});

		assertThat(buy(10, 10_000).type()).isEqualTo(Type.ACCEPTED);

		assertThat(only().getStatus()).isEqualTo(OrderStatus.ACCEPTED);
		assertThat(only().getFilledQuantity()).isZero();
	}

	@Test
	@DisplayName("나눠서 체결되면 합계를 더하고 전량이면 FILLED가 된다")
	void sumsPartialFills() {
		buy(10, 10_000);

		track(List.of("0000001"), fill(10_000, 3, 7));
		assertThat(only().getStatus()).isEqualTo(OrderStatus.ACCEPTED);
		assertThat(only().getFilledQuantity()).isEqualTo(3);

		track(List.of(), fill(10_000, 3, 7), fill(10_100, 7, 0));
		assertThat(only().getStatus()).isEqualTo(OrderStatus.FILLED);
		assertThat(only().averageFillPrice()).isEqualByComparingTo("10070");
	}

	@Test
	@DisplayName("접수 여부를 모르는 주문은 다시 보내지 않고 그 종목의 새 주문을 막는다")
	void unconfirmedOrderBlocksStock() {
		when(client.buyAtMarket(any(), anyLong()))
			.thenThrow(new KiwoomApiException("kt10000", Reason.UNCONFIRMED, "시간 초과"));

		assertThat(buy(10, 10_000).type()).isEqualTo(Type.UNKNOWN);
		assertThat(buy(10, 10_000).type()).isEqualTo(Type.BLOCKED);
		assertThat(submit(Decision.Type.STOP_LOSS, 10, 9_000).type()).isEqualTo(Type.BLOCKED);
		verify(client, times(1)).buyAtMarket(any(), anyLong());

		service.confirmNotAccepted(only().getId());
		assertThat(submit(Decision.Type.STOP_LOSS, 10, 9_000).type()).isEqualTo(Type.ACCEPTED);
	}

	@Test
	@DisplayName("사람이 주문번호를 연결하면 체결을 다시 확인한다")
	void linkedOrderIsTracked() {
		when(client.buyAtMarket(any(), anyLong()))
			.thenThrow(new KiwoomApiException("kt10000", Reason.UNCONFIRMED, "시간 초과"));
		buy(10, 10_000);

		service.linkOrderNumber(only().getId(), "0000001");
		track(List.of(), fill(10_000, 10, 0));

		assertThat(only().getStatus()).isEqualTo(OrderStatus.FILLED);
	}

	@Test
	@DisplayName("끝나지 않은 주문이 있는 종목은 DB도 두 번째 주문을 거부한다")
	void databaseAllowsOneUnfinishedOrderPerStock() {
		buy(10, 10_000);
		TradeOrder second = new TradeOrder(STOCK, decision(Decision.Type.BUY, 1), 10_000,
				LocalDateTime.of(2026, 12, 22, 10, 0));

		assertThatThrownBy(() -> orders.saveAndFlush(second)).isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	@DisplayName("앱이 응답을 받기 전에 꺼졌으면 다시 켤 때 확인 대상으로 바꾼다")
	void interruptedOrderNeedsReview() {
		orders.saveAndFlush(new TradeOrder(STOCK, decision(Decision.Type.BUY, 1), 10_000,
				LocalDateTime.of(2026, 12, 22, 10, 0)));

		tracker.recover();

		assertThat(only().getStatus()).isEqualTo(OrderStatus.UNKNOWN);
	}

	@Test
	@DisplayName("미체결에도 체결에도 없는 주문은 취소로 짐작하지 않는다")
	void missingOrderIsNotAssumedCanceled() {
		buy(10, 10_000);

		for (int i = 0; i < 4; i++) {
			track(List.of());
		}
		assertThat(only().getStatus()).isEqualTo(OrderStatus.ACCEPTED);
		track(List.of());
		assertThat(only().getStatus()).isEqualTo(OrderStatus.UNKNOWN);

		service.confirmClosed(only().getId());
		assertThat(only().getStatus()).isEqualTo(OrderStatus.CANCELED);
	}

	@Test
	@DisplayName("체결과 미체결의 합이 주문 수량과 다르면 반영하지 않는다")
	void inconsistentFillsAreNotApplied() {
		buy(10, 10_000);

		track(List.of("0000001"), fill(10_000, 3, 7), fill(10_000, 5, 5));

		assertThat(only().getStatus()).isEqualTo(OrderStatus.UNKNOWN);
		assertThat(only().getFilledQuantity()).isZero();
	}

	@Test
	@DisplayName("지난 날짜의 주문은 같은 번호의 오늘 체결과 맞추지 않는다")
	void oldOrderIsNotMatchedToTodaysFills() {
		buy(10, 10_000);
		clock.now = Instant.parse("2026-12-23T01:00:00Z");

		track(List.of(), fill(10_000, 10, 0));

		assertThat(only().getStatus()).isEqualTo(OrderStatus.UNKNOWN);
		assertThat(only().getFilledQuantity()).isZero();
	}

	@Test
	@DisplayName("긴급 정지는 미체결을 취소하고, 일부 체결된 수량은 남긴다")
	void stopCancelsOpenOrders() {
		buy(10, 10_000);
		track(List.of("0000001"), fill(10_000, 3, 7));

		service.stop();

		verify(client).cancelRemaining("0000001", STOCK);
		assertThat(only().getStatus()).as("취소 접수도 취소 완료가 아니다").isEqualTo(OrderStatus.ACCEPTED);
		for (int i = 0; i < 3; i++) {
			track(List.of(), fill(10_000, 3, 0));
		}
		assertThat(only().getStatus()).isEqualTo(OrderStatus.CANCELED);
		assertThat(only().getFilledQuantity()).isEqualTo(3);
	}

	@Test
	@DisplayName("취소가 거부되면 취소를 요청한 것으로 보지 않는다")
	void rejectedCancelIsNotRecorded() {
		buy(10, 10_000);
		doThrow(new KiwoomApiException("kt10003", Reason.OTHER, "이미 체결")).when(client).cancelRemaining(any(), any());

		service.stop();

		assertThat(only().isCancelRequested()).isFalse();
	}

	@Test
	@DisplayName("긴급 정지 중에는 매수와 매도를 모두 막고, 앱을 다시 켜도 유지한다")
	void stopBlocksEverythingAndPersists() {
		service.stop();
		OrderService restarted = new OrderService(orders, switches, client, new OrderLimits(1, 1), clock);

		assertThat(buy(1, 10_000).type()).isEqualTo(Type.BLOCKED);
		assertThat(submit(Decision.Type.SELL, 1, 10_000).type()).isEqualTo(Type.BLOCKED);
		assertThat(restarted.isStopped()).isTrue();
		verifyNoInteractions(client);
	}

	@Test
	@DisplayName("평일 9시부터 15시 30분 전까지만 주문한다")
	void ordersOnlyDuringMarketHours() {
		for (String closed : List.of("2026-12-21T23:59:59Z", "2026-12-22T06:30:00Z", "2026-12-26T01:00:00Z")) {
			clock.now = Instant.parse(closed);
			assertThat(buy(1, 10_000).type()).as(closed).isEqualTo(Type.BLOCKED);
		}
		clock.now = Instant.parse("2026-12-22T00:00:00Z");
		assertThat(buy(1, 10_000).type()).isEqualTo(Type.ACCEPTED);
	}

	@Test
	@DisplayName("한 번의 한도는 매수에만 적용한다")
	void orderLimitAppliesToBuysOnly() {
		assertThat(buy(101, 10_000).type()).isEqualTo(Type.BLOCKED);
		assertThat(submit(Decision.Type.SELL, 101, 10_000).type()).isEqualTo(Type.ACCEPTED);
	}

	@Test
	@DisplayName("하루 한도는 끝나지 않은 매수까지 더하고, 정확히 한도까지는 허용한다")
	void dailyLimitIncludesOpenBuys() {
		buy(100, 10_000);
		when(client.buyAtMarket(any(), anyLong())).thenReturn("0000003");

		assertThat(service.submit("000002", decision(Decision.Type.BUY, 51), 10_000).type()).isEqualTo(Type.BLOCKED);
		assertThat(service.submit("000002", decision(Decision.Type.BUY, 50), 10_000).type()).isEqualTo(Type.ACCEPTED);
	}

	@Test
	@DisplayName("같은 종목이 하루에 3번 거부되면 더 주문하지 않는다")
	void stopsAfterRepeatedRejections() {
		when(client.buyAtMarket(any(), anyLong()))
			.thenThrow(new KiwoomApiException("kt10000", Reason.OTHER, "증거금 부족"));

		for (int i = 0; i < 3; i++) {
			assertThat(buy(1, 10_000).type()).isEqualTo(Type.REJECTED);
		}
		assertThat(buy(1, 10_000).type()).isEqualTo(Type.BLOCKED);
	}

	@Test
	@DisplayName("끝나지 않은 주문이 없으면 키움을 부르지 않는다")
	void doesNotPollWithoutOpenOrders() {
		tracker.track();

		verifyNoInteractions(client);
	}

	private OrderResult buy(long quantity, long price) {
		return submit(Decision.Type.BUY, quantity, price);
	}

	private OrderResult submit(Decision.Type type, long quantity, long price) {
		return service.submit(STOCK, decision(type, quantity), price);
	}

	private static Decision decision(Decision.Type type, long quantity) {
		return new Decision(type, 1, quantity, "테스트");
	}

	private void track(List<String> openNumbers, Fill... fills) {
		when(client.openOrderNumbers()).thenReturn(openNumbers);
		when(client.fills()).thenReturn(List.of(fills));
		tracker.track();
	}

	private static Fill fill(long price, long quantity, long remaining) {
		return new Fill("0000001", STOCK, price, quantity, remaining);
	}

	private TradeOrder only() {
		assertThat(orders.count()).isEqualTo(1);
		return orders.findAll().get(0);
	}

	private static class TestClock extends Clock {

		private Instant now;

		TestClock(String now) {
			this.now = Instant.parse(now);
		}

		@Override
		public Instant instant() {
			return now;
		}

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return Clock.fixed(now, zone);
		}
	}
}
