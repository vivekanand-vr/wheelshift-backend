package com.wheelshiftpro.repository;

import com.wheelshiftpro.entity.FileAccessLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface FileAccessLogRepository extends JpaRepository<FileAccessLog, Long> {

    Page<FileAccessLog> findByFileIdOrderByAccessedAtDesc(String fileId, Pageable pageable);
}
