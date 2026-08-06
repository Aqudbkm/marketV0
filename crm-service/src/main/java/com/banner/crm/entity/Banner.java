package com.banner.crm.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

/**
 * Banner实体类
 * CRM系统的唯一数据源
 */
@Entity
@Table(name = "banner", indexes = {
    @Index(name = "idx_time", columnList = "start_date,end_date"),
    @Index(name = "idx_update_time", columnList = "update_time")
})
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Banner {
    
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "banner_id")
    private Long bannerId;
    
    @Column(name = "start_date", nullable = false)
    private LocalDateTime startDate;
    
    @Column(name = "end_date", nullable = false)
    private LocalDateTime endDate;
    
    /**
     * 版本号，每次更新+1
     */
    @Column(name = "version")
    @Builder.Default
    private Long version = 0L;
    
    /**
     * 更新时间，自动维护
     */
    @Column(name = "update_time")
    @UpdateTimestamp
    private LocalDateTime updateTime;
    
    /**
     * 版本号自增
     */
    public void incrementVersion() {
        this.version = this.version + 1;
    }
}
