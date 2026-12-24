package com.jobradar.app.repository;

import com.jobradar.app.model.CareerPage;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface CareerPageRepository extends JpaRepository<CareerPage, Long> {

    Optional<CareerPage> findByUrl(String url);
}
