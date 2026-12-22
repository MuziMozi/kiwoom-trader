package com.kiwoom.trader.client;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** 실행할 때 --kiwoom.check=true 를 주면 모의투자 서버에 연결되는지 확인한다. 금액은 로그에 남기지 않는다. */
@Component
@ConditionalOnProperty(name = "kiwoom.check", havingValue = "true")
class KiwoomConnectionCheck implements ApplicationRunner {

	private static final Logger log = LoggerFactory.getLogger(KiwoomConnectionCheck.class);

	private final KiwoomAccountClient accountClient;

	KiwoomConnectionCheck(KiwoomAccountClient accountClient) {
		this.accountClient = accountClient;
	}

	@Override
	public void run(ApplicationArguments args) {
		try {
			int count = accountClient.getBalance().holdings().size();
			log.info("키움 모의투자 연결 확인 완료: 보유 종목 {}개", count);
		}
		catch (KiwoomApiException e) {
			log.error("키움 모의투자 연결 실패: {}", e.getMessage());
		}
	}
}
