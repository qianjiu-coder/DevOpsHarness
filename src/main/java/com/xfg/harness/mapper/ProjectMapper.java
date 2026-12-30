package com.xfg.harness.mapper;

import com.xfg.harness.entity.Project;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 项目配置表 MyBatis Mapper (Day 1 核心实现)
 */
public interface ProjectMapper {

    int insert(Project project);

    Project selectById(@Param("id") Long id);

    Project selectByName(@Param("name") String name);

    List<Project> selectAll();

    int updateById(Project project);

    int deleteById(@Param("id") Long id);
}
