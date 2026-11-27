package com.shurimp.weet_remake

import org.springframework.boot.fromApplication
import org.springframework.boot.with


fun main(args: Array<String>) {
	fromApplication<WeetRemakeApplication>().with(TestcontainersConfiguration::class).run(*args)
}
