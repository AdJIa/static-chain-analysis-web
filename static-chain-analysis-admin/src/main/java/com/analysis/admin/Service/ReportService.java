package com.analysis.admin.Service;

import com.analysis.admin.Mapper.AnalysisChainLinkMapper;
import com.analysis.admin.Mapper.AnalysisSimpleReportMapper;
import com.analysis.admin.Pojo.Entities.AnalysisChainEdge;
import com.analysis.admin.Pojo.Entities.AnalysisChainLink;
import com.analysis.admin.Pojo.Entities.AnalysisChainNodeEntity;
import com.analysis.admin.Pojo.Entities.AnalysisSimpleReport;
import com.analysis.admin.Pojo.Responses.ChainLinkResponse;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

@Service
public class ReportService {

    @Resource
    private AnalysisSimpleReportMapper analysisSimpleReportMapper;
    
    @Resource
    private AnalysisChainLinkMapper analysisChainLinkMapper;

    public List<AnalysisSimpleReport> getReports(Integer taskId){
        return analysisSimpleReportMapper.getReportByTaskId(taskId);
    }
    
    /**
     * 获取调用链路详情（包含节点和边）
     */
    public List<ChainLinkResponse> getChainLinks(Integer taskId) {
        List<AnalysisChainLink> links = analysisChainLinkMapper.getChainLinksByTaskId(taskId);
        List<ChainLinkResponse> result = new ArrayList<>();
        
        for (AnalysisChainLink link : links) {
            ChainLinkResponse response = new ChainLinkResponse();
            response.setLink(link);
            
            // 查询节点
            List<AnalysisChainNodeEntity> nodes = analysisChainLinkMapper.getChainNodesByLinkId(link.getId());
            List<ChainLinkResponse.ChainNodeResponse> nodeResponses = nodes.stream().map(node -> {
                ChainLinkResponse.ChainNodeResponse nodeResponse = new ChainLinkResponse.ChainNodeResponse();
                nodeResponse.setId(node.getId());
                nodeResponse.setClassName(node.getClassName());
                nodeResponse.setMethodName(node.getMethodName());
                nodeResponse.setNodeType(node.getNodeType());
                nodeResponse.setSequenceNum(node.getSequenceNum());
                return nodeResponse;
            }).collect(Collectors.toList());
            response.setNodes(nodeResponses);
            
            // 查询边
            List<AnalysisChainEdge> edges = analysisChainLinkMapper.getChainEdgesByLinkId(link.getId());
            List<ChainLinkResponse.ChainEdgeResponse> edgeResponses = edges.stream().map(edge -> {
                ChainLinkResponse.ChainEdgeResponse edgeResponse = new ChainLinkResponse.ChainEdgeResponse();
                edgeResponse.setFromNodeId(edge.getFromNodeId());
                edgeResponse.setToNodeId(edge.getToNodeId());
                return edgeResponse;
            }).collect(Collectors.toList());
            response.setEdges(edgeResponses);
            
            result.add(response);
        }
        
        return result;
    }
}
