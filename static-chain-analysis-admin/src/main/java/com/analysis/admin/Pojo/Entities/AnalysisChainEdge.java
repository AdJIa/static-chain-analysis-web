package com.analysis.admin.Pojo.Entities;

import lombok.Data;

import java.util.Date;

@Data
public class AnalysisChainEdge {
    private Integer id;
    private Integer linkId;
    private Integer fromNodeId;
    private Integer toNodeId;
    private Date createTime;
}



