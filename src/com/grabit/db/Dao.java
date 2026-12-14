package com.grabit.db;

import java.util.List;
import java.util.Optional;

/**
 * GENERICS: a generic interface. Data Access Object = "the one class that talks to a table".
 * T is the Java type stored (MenuItem, Order, Feedback), ID is the type of its primary key (String here).
 * Callers program against Dao&lt;T, ID&gt; and never see SQL.
 */
public interface Dao<T, ID> {

    /** Insert or update. */
    void save(T entity);

    Optional<T> findById(ID id);

    List<T> findAll();

    /** @return true when a row was removed */
    boolean deleteById(ID id);

    long count();
}
