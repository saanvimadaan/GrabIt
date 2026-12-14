package com.grabit.db;

/**
 * GENERICS + JDBC: base class of the table-per-entity DAOs. It inherits the connection and transaction
 * helpers from JdbcSupport and promises the Dao&lt;T, ID&gt; operations. Two type parameters, both chosen by
 * the subclass: {@code MenuDao extends JdbcDao<MenuItem, String>}.
 */
public abstract class JdbcDao<T, ID> extends JdbcSupport implements Dao<T, ID> {

    protected JdbcDao(Jdbc.ConnectionSource source) {
        super(source);
    }
}
