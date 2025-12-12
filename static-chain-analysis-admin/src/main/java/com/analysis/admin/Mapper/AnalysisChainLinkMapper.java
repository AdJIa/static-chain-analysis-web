package com.analysis.admin.Mapper;

import com.analysis.admin.Pojo.Entities.AnalysisChainLink;
import com.analysis.admin.Pojo.Entities.AnalysisChainNodeEntity;
import com.analysis.admin.Pojo.Entities.AnalysisChainEdge;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface AnalysisChainLinkMapper {
    /**
     * 插入链路记录
     */
    Integer insertChainLink(@Param("link") AnalysisChainLink link);
    
    /**
     * 批量插入链路节点
     */
    Integer insertChainNodes(@Param("nodes") List<AnalysisChainNodeEntity> nodes);
    
    /**
     * 批量插入链路边
     */
    Integer insertChainEdges(@Param("edges") List<AnalysisChainEdge> edges);
    
    /**
     * 根据任务ID查询链路
     */
    List<AnalysisChainLink> getChainLinksByTaskId(@Param("taskId") Integer taskId);
    
    /**
     * 根据链路ID、类名和方法名查询节点ID
     */
    Integer getNodeIdByLinkAndMethod(@Param("linkId") Integer linkId, 
                                     @Param("className") String className,
                                     @Param("methodName") String methodName);
    
    /**
     * 单个插入节点（用于获取生成的ID）
     */
    Integer insertChainNode(@Param("node") AnalysisChainNodeEntity node);
    
    /**
     * 根据链路ID查询节点列表
     */
    List<AnalysisChainNodeEntity> getChainNodesByLinkId(@Param("linkId") Integer linkId);
    
    /**
     * 根据链路ID查询边列表
     */
    List<AnalysisChainEdge> getChainEdgesByLinkId(@Param("linkId") Integer linkId);
}

