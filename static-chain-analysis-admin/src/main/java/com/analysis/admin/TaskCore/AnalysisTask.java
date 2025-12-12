package com.analysis.admin.TaskCore;

import com.analysis.admin.Code.Response;
import com.analysis.admin.Code.TaskStatus;
import com.analysis.admin.Dto.Task.AnalysisTaskDTO;
import com.analysis.admin.Enums.TaskTypeEnum;
import com.analysis.admin.Mapper.AnalysisChainLinkMapper;
import com.analysis.admin.Mapper.AnalysisSimpleReportMapper;
import com.analysis.admin.Mapper.TaskInfoMapper;
import com.analysis.admin.Pojo.Entities.AnalysisChainEdge;
import com.analysis.admin.Pojo.Entities.AnalysisChainLink;
import com.analysis.admin.Pojo.Entities.AnalysisChainNodeEntity;
import com.analysis.admin.Pojo.Entities.AnalysisSimpleReport;
import com.analysis.admin.Utils.ChainDataConverter;
import com.analysis.admin.Pojo.Requests.TaskExecutionRequest;
import com.analysis.admin.Pojo.Responses.TaskExecutionResponse;
import com.analysis.admin.Service.ScanServiceV3;
import com.analysis.admin.TaskCore.Base.BaseTaskExecutor;
import com.analysis.core.Entitys.Chain.ChainNode;
import com.analysis.core.Entitys.DTO.RecordDTO;
import com.analysis.core.Enums.JdkVersionEnum;
import com.analysis.core.Utils.ChainUtils;
import com.analysis.core.Utils.ParseUtils;
import com.analysis.tools.Pojo.Response.Pair;
import com.analysis.tools.Utils.BasicUtil;
import com.analysis.tools.Utils.FileUtil;
import com.analysis.tools.Utils.ThreadUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.util.*;
import java.util.Arrays;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;

import static com.analysis.tools.Config.Code.*;

@Slf4j
@Component
public class AnalysisTask extends BaseTaskExecutor {

    @Autowired
    private ScanServiceV3 scanService;

    @Resource(name = "cpuTaskThreadPool")
    private ThreadPoolExecutor taskThreadPool;

    @Resource
    private TaskInfoMapper taskInfoMapper;

    @Resource
    private AnalysisSimpleReportMapper analysisSimpleReportMapper;

    @Resource
    private AnalysisChainLinkMapper analysisChainLinkMapper;

    public AnalysisTask() {
        super(TaskTypeEnum.ANALYSIS_TASK);
    }

    @Override
    public Response<TaskExecutionResponse> execute(TaskExecutionRequest<?> request) {
        AnalysisTaskDTO analysisTaskDTO = (AnalysisTaskDTO) request.getTaskPO();
        TaskExecutionResponse response = new TaskExecutionResponse();

        if (analysisTaskDTO.getPreRun() != null){
            analysisTaskDTO.getPreRun().run();
        }
        if (analysisTaskDTO.getPreRun() != null && !analysisTaskDTO.getPreRun().isSuccess()) {
            analysisTaskDTO.getTaskInfo().setStatus(TaskStatus.FAILD.code);
            taskInfoMapper.updateTaskInfo(analysisTaskDTO.getTaskInfo());
            return Response.failed(response);
        }
        // analysis
        String basePath = BasicUtil.getBranchFullPath(
                analysisTaskDTO.getRootPath(), analysisTaskDTO.getCompareInfo().getBase(), analysisTaskDTO.getCompareInfo().getBaseCommitId()
        );
        String comparePath = BasicUtil.getBranchFullPath(
                analysisTaskDTO.getRootPath(), analysisTaskDTO.getCompareInfo().getCompare(), analysisTaskDTO.getCompareInfo().getCompareCommitId()
        );

        try {
            Map<String, List<String>> modules = scanService.getModuleDiff(basePath, comparePath);
            List<String> newModules = modules.get("newModules");
            List<String> normalModules = modules.get("normalModules");
            List<String> allModules = new ArrayList<>();
            allModules.addAll(newModules);
            allModules.addAll(normalModules);

            // 第一次遍历字节码文件，主要是记录入口
            RecordDTO recorders = scanService.recordProjectClass(JdkVersionEnum.JDK17, allModules);
            // 第二次遍历字节码文件，主要是记录调用关系
            scanService.scanRelationShips(JdkVersionEnum.JDK17, allModules, recorders);

            log.info("检查更新");
            List<String> update = new ArrayList<>();
            for (String module : newModules){
                // 新模块的所有代码加入update
                List<String> scan = FileUtil.scanForDirectory(module);
                for (String file : scan){
                    List<String> scanMethods = ParseUtils.scanMethods(file);
                    update.addAll(scanMethods);
                }
            }
            update.addAll(ChainUtils.getProjectUpdateMethod(normalModules, basePath, comparePath, true));
            log.info("检查更新完毕，开始解析调用链");

            log.info("开始解析调用链");
            Map<String, Future<Pair<ChainNode, List<RecordDTO.Entrance>>>> futures = new HashMap<>();
            update.forEach(method -> {
                String className = method.substring(0, method.indexOf(METHOD_SPLIT));
                String methodName = method.substring(method.indexOf(METHOD_SPLIT) + 1);
                ChainNode startNode = ChainNode.builder()
                        .currentClassName(className)
                        .currentMethodName(methodName)
                        .build();
                futures.put(method, taskThreadPool.submit(() -> {
                    // 解析调用链
                    return ChainUtils.getChainFromUpdateMethod(startNode, recorders);
                }));
            });
            ThreadUtil.ThreadMapResult<String, Pair<ChainNode, List<RecordDTO.Entrance>>> relationShips = ThreadUtil.getFutureResult("逆向解析调用链", futures);

            List<AnalysisSimpleReport> analysisSimpleReports = new ArrayList<>();
            if (analysisTaskDTO.getTaskInfo() == null){
                // 测试链路，直接返回
                return Response.success(response);
            }
            log.info("解析调用链完毕，开始生成报告");
            Set<String> apis = new HashSet<>();
            
            // 存储完整调用链路数据
            List<AnalysisChainLink> allChainLinks = new ArrayList<>();
            List<AnalysisChainNodeEntity> allChainNodes = new ArrayList<>();
            List<AnalysisChainEdge> allChainEdges = new ArrayList<>();
            
            relationShips.getResult().forEach((changedMethod, value) -> {
                ChainNode chainNode = value.getFirst();
                List<RecordDTO.Entrance> entrances = value.getSecond();
                
                entrances.forEach(entrance -> {
                    String api = String.join(",", entrance.getValue());
                    // 去重
                    if (!apis.contains(api)){
                        apis.add(api);
                        AnalysisSimpleReport analysisSimpleReport = new AnalysisSimpleReport();
                        analysisSimpleReport.setTaskId(analysisTaskDTO.getTaskInfo().getId());
                        analysisSimpleReport.setType(entrance.getType());
                        analysisSimpleReport.setApiName(api);
                        analysisSimpleReports.add(analysisSimpleReport);
                    }
                    
                    // 查找入口节点（从ChainNode树中找到对应入口的节点）
                    String[] entranceInfo = findEntranceNode(chainNode, entrance, recorders);
                    if (entranceInfo != null && entranceInfo.length == 2) {
                        String entranceClassName = entranceInfo[0];
                        String entranceMethodName = entranceInfo[1];
                        
                        // 转换为链路数据
                        List<ChainDataConverter.ChainLinkData> chainLinkDataList = 
                            ChainDataConverter.convertToChainData(
                                changedMethod, 
                                chainNode, 
                                entrance, 
                                entranceClassName,
                                entranceMethodName,
                                analysisTaskDTO.getTaskInfo().getId()
                            );
                        
                        // 保存链路数据
                        for (ChainDataConverter.ChainLinkData linkData : chainLinkDataList) {
                            allChainLinks.add(linkData.getLink());
                            
                            // 保存链路（获取生成的ID）
                            analysisChainLinkMapper.insertChainLink(linkData.getLink());
                            Integer linkId = linkData.getLink().getId();
                            
                            // 转换为节点实体
                            List<AnalysisChainNodeEntity> nodes = linkData.toNodeEntities(linkId);
                            allChainNodes.addAll(nodes);
                            
                            // 逐个插入节点并获取ID（用于创建边）
                            Map<String, Integer> nodeKeyToId = new HashMap<>();
                            for (AnalysisChainNodeEntity node : nodes) {
                                String nodeKey = node.getClassName() + METHOD_SPLIT + node.getMethodName();
                                // 逐个插入节点以获取ID
                                analysisChainLinkMapper.insertChainNode(node);
                                if (node.getId() != null) {
                                    nodeKeyToId.put(nodeKey, node.getId());
                                }
                            }
                            
                            // 获取边的关系
                            List<ChainDataConverter.EdgeRelation> edgeRelations = 
                                linkData.getEdgeRelations(linkData.getPath());
                            
                            // 创建边实体（使用已获取的节点ID）
                            List<AnalysisChainEdge> edges = createEdgesFromRelations(
                                linkId, edgeRelations, nodeKeyToId
                            );
                            allChainEdges.addAll(edges);
                            
                            // 批量插入边
                            if (!edges.isEmpty()) {
                                analysisChainLinkMapper.insertChainEdges(edges);
                            }
                        }
                    }
                });
            });
            int fromIndex = 0;
            while (fromIndex != analysisSimpleReports.size()){
                // 300条为batch，批量插入
                analysisSimpleReportMapper.insertReports(analysisSimpleReports.subList(
                        fromIndex, Math.min(fromIndex + 300, analysisSimpleReports.size())
                ));
                fromIndex = Math.min(fromIndex + 300, analysisSimpleReports.size());
            }
            analysisTaskDTO.getTaskInfo().setStatus(TaskStatus.SUCCESS.code);
            taskInfoMapper.updateTaskInfo(analysisTaskDTO.getTaskInfo());
            log.info("解析任务执行成功");
        } catch (Exception e) {
            log.error("analysis error: {}", e.getMessage());
            analysisTaskDTO.getTaskInfo().setStatus(TaskStatus.FAILD.code);
            taskInfoMapper.updateTaskInfo(analysisTaskDTO.getTaskInfo());
            throw new RuntimeException(e);
        }
        if (analysisTaskDTO.getCallBack() != null){
            analysisTaskDTO.getCallBack().run();
        }

        return Response.success(response);
    }
    
    /**
     * 从ChainNode树中查找入口节点，返回[className, methodName]
     */
    private String[] findEntranceNode(ChainNode root, RecordDTO.Entrance entrance, RecordDTO recorders) {
        if (root == null || entrance == null) {
            return null;
        }
        
        return findEntranceNodeRecursive(root, entrance, recorders, new HashSet<>());
    }
    
    private String[] findEntranceNodeRecursive(
            ChainNode node, 
            RecordDTO.Entrance entrance, 
            RecordDTO recorders,
            Set<String> visited) {
        
        if (node == null) {
            return null;
        }
        
        String nodeKey = node.getCurrentClassName() + METHOD_SPLIT + node.getCurrentMethodName();
        
        if (visited.contains(nodeKey)) {
            return null;
        }
        visited.add(nodeKey);
        
        // 检查当前节点是否是入口
        RecordDTO.Entrance currentEntrance = recorders.checkEntrance(
            node.getCurrentClassName(), 
            node.getCurrentMethodName()
        );
        
        if (currentEntrance != null && currentEntrance.getType().equals(entrance.getType())) {
            // 检查value是否匹配
            if (entrance.getValue() != null && currentEntrance.getValue() != null) {
                // 如果类型匹配，返回节点信息
                return new String[]{node.getCurrentClassName(), node.getCurrentMethodName()};
            }
        }
        
        // 在prevs中查找
        if (node.getPrevs() != null) {
            for (ChainNode prevNode : node.getPrevs().values()) {
                String[] result = findEntranceNodeRecursive(prevNode, entrance, recorders, visited);
                if (result != null) {
                    return result;
                }
            }
        }
        
        // 在nexts中查找
        if (node.getNexts() != null) {
            for (ChainNode nextNode : node.getNexts().values()) {
                String[] result = findEntranceNodeRecursive(nextNode, entrance, recorders, visited);
                if (result != null) {
                    return result;
                }
            }
        }
        
        return null;
    }
    
    /**
     * 从边关系和节点ID映射创建边实体
     */
    private List<AnalysisChainEdge> createEdgesFromRelations(
            Integer linkId,
            List<ChainDataConverter.EdgeRelation> edgeRelations,
            Map<String, Integer> nodeKeyToId) {
        
        List<AnalysisChainEdge> edges = new ArrayList<>();
        
        for (ChainDataConverter.EdgeRelation edgeRelation : edgeRelations) {
            Integer fromNodeId = nodeKeyToId.get(edgeRelation.getFromNodeKey());
            Integer toNodeId = nodeKeyToId.get(edgeRelation.getToNodeKey());
            
            if (fromNodeId != null && toNodeId != null) {
                AnalysisChainEdge edge = new AnalysisChainEdge();
                edge.setLinkId(linkId);
                edge.setFromNodeId(fromNodeId);
                edge.setToNodeId(toNodeId);
                edges.add(edge);
            } else {
                log.warn("无法创建边，节点ID缺失: from={}, to={}", 
                    edgeRelation.getFromNodeKey(), edgeRelation.getToNodeKey());
            }
        }
        
        return edges;
    }
}
