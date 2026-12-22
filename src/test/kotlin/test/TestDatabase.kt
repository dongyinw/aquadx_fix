package test

import icu.samnyan.aqua.net.db.AquaNetUser
import icu.samnyan.aqua.sega.general.PlayerTx
import icu.samnyan.aqua.sega.general.model.Card
import icu.samnyan.aqua.sega.maimai2.model.Mai2Repos
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserDetail
import icu.samnyan.aqua.sega.util.GameDataService
import jakarta.persistence.EntityManager
import jakarta.persistence.EntityManagerFactory
import org.hibernate.community.dialect.SQLiteDialect
import org.hibernate.community.dialect.identity.SQLiteIdentityColumnSupport
import org.hibernate.type.SqlTypes
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory
import org.springframework.jdbc.datasource.SingleConnectionDataSource
import org.springframework.orm.jpa.JpaTransactionManager
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean
import org.springframework.orm.jpa.SharedEntityManagerCreator
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter
import org.springframework.transaction.TransactionManager
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource
import org.springframework.transaction.interceptor.TransactionInterceptor
import org.springframework.transaction.support.TransactionTemplate
import kotlin.reflect.full.primaryConstructor
import kotlin.reflect.jvm.jvmErasure

/** SQLite only fills in the id of a new row when the column is an "integer"; Hibernate leaves the type out. */
class TestDialect : SQLiteDialect() {
    override fun getIdentityColumnSupport() = object : SQLiteIdentityColumnSupport() {
        override fun hasDataTypeInIdentityColumn() = true
        override fun getIdentityColumnString(type: Int) = ""
    }

    override fun columnType(sqlTypeCode: Int): String = if (sqlTypeCode == SqlTypes.BIGINT) "integer" else super.columnType(sqlTypeCode)
}

/**
 * An empty in-memory database with the tables of the entities, for tests that have to run the real queries. The
 * tables are made from the entities and not by the migrations, which are written for MariaDB.
 */
class TestDatabase : AutoCloseable {
    private val source = SingleConnectionDataSource("jdbc:sqlite::memory:", true)
    private val factory = LocalContainerEntityManagerFactoryBean().apply {
        setDataSource(source)
        setPackagesToScan("icu.samnyan.aqua")
        jpaVendorAdapter = HibernateJpaVendorAdapter()
        setJpaPropertyMap(mapOf(
            "hibernate.dialect" to TestDialect::class.java.name,
            "hibernate.physical_naming_strategy" to "org.hibernate.boot.model.naming.PhysicalNamingStrategySnakeCaseImpl",
            "hibernate.hbm2ddl.auto" to "create",
        ))
        afterPropertiesSet()
    }
    private val emf: EntityManagerFactory = factory.getObject()!!
    val em: EntityManager = SharedEntityManagerCreator.createSharedEntityManager(emf)
    val transactions = JpaTransactionManager(emf)
    val players = PlayerTx(transactions, em)
    val repositories = JpaRepositoryFactory(em).apply {
        // Without Spring around it, a repository does not start its own transactions.
        addRepositoryProxyPostProcessor { proxy, _ ->
            proxy.addAdvice(0, TransactionInterceptor(transactions as TransactionManager, AnnotationTransactionAttributeSource()))
        }
    }

    inline fun <reified R : Any> repo(): R = repositories.getRepository(R::class.java)

    val mai2: Mai2Repos = repos()

    /** One of the classes that hold all repositories of a game. */
    inline fun <reified R : Any> repos(): R = R::class.primaryConstructor!!.let { new ->
        new.callBy(new.parameters.associateWith {
            if (it.type.jvmErasure == GameDataService::class) gameData else repositories.getRepository(it.type.jvmErasure.java)
        })
    }

    fun <T> tx(block: () -> T): T {
        @Suppress("UNCHECKED_CAST")
        return TransactionTemplate(transactions).execute { block() } as T
    }

    /** A website account with its account card and a maimai profile. */
    fun player(extId: Long, name: String = "P$extId", edit: (Mai2UserDetail, Card, AquaNetUser) -> Unit = { _, _, _ -> }): Mai2UserDetail = tx {
        val card = Card(extId = extId, luid = "card-$extId", isGhost = true)
        val account = AquaNetUser(username = "u$extId", email = "u$extId@example.com", ghostCard = card)
        val profile = Mai2UserDetail(userName = name)
        edit(profile, card, account)
        em.persist(card)
        em.persist(account)
        card.aquaUser = account
        profile.card = card
        em.persist(profile)
        profile
    }

    override fun close() {
        factory.destroy()
        source.destroy()
    }

    companion object {
        val gameData by lazy { GameDataService() }
    }
}
