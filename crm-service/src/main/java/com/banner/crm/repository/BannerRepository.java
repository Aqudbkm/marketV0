package com.banner.crm.repository;

import com.banner.crm.entity.Banner;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Banner数据访问层
 */
@Repository
public interface BannerRepository extends JpaRepository<Banner, Long> {
    
    /**
     * 查询指定时间后变更的Banner
     */
    @Query("SELECT b FROM Banner b WHERE b.updateTime > :updateTime ORDER BY b.updateTime ASC")
    List<Banner> findByUpdateTimeAfter(@Param("updateTime") LocalDateTime updateTime);
    
    /**
     * 查询当前有效的Banner
     */
    @Query("SELECT b FROM Banner b WHERE b.startDate <= :now AND b.endDate >= :now")
    List<Banner> findActiveBanners(@Param("now") LocalDateTime now);
    
    /**
     * 查询即将生效的Banner（未来5分钟内）
     */
    @Query("SELECT b FROM Banner b WHERE b.startDate BETWEEN :now AND :future AND b.endDate >= :now")
    List<Banner> findUpcomingBanners(@Param("now") LocalDateTime now, @Param("future") LocalDateTime future);
}
