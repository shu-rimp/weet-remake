package com.shurimp.weet_remake

import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import

@Import(TestcontainersConfiguration::class)
@SpringBootTest
class WeetRemakeApplicationTests {

	@Test
	fun contextLoads() {
	}

}
