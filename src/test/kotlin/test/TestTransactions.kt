package test

import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.SimpleTransactionStatus

/** A transaction manager without a database behind it, for services that open their own transactions. */
fun testTransactions(): PlatformTransactionManager = mock(PlatformTransactionManager::class.java).also {
    `when`(it.getTransaction(any())).thenAnswer { SimpleTransactionStatus() }
}
