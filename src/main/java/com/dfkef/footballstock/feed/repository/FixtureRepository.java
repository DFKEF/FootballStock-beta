package com.dfkef.footballstock.feed.repository;

import com.dfkef.footballstock.feed.domain.Fixture;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FixtureRepository extends JpaRepository<Fixture, Long> {
}
