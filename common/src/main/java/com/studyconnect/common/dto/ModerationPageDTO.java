package com.studyconnect.common.dto;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/** Một trang kết quả của Moderator Center: chỉ một trong ba danh sách có dữ liệu tùy action. */
public class ModerationPageDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private List<ReportDTO> reports = new ArrayList<>();
    private List<RestrictionDTO> restrictions = new ArrayList<>();
    private List<ModerationActionDTO> actions = new ArrayList<>();
    private int page;
    private int pageSize;
    private long total;

    public List<ReportDTO> getReports() { return reports == null ? List.of() : reports; }
    public void setReports(List<ReportDTO> reports) { this.reports = reports == null ? new ArrayList<>() : reports; }
    public List<RestrictionDTO> getRestrictions() { return restrictions == null ? List.of() : restrictions; }
    public void setRestrictions(List<RestrictionDTO> restrictions) {
        this.restrictions = restrictions == null ? new ArrayList<>() : restrictions;
    }
    public List<ModerationActionDTO> getActions() { return actions == null ? List.of() : actions; }
    public void setActions(List<ModerationActionDTO> actions) { this.actions = actions == null ? new ArrayList<>() : actions; }
    public int getPage() { return page; }
    public void setPage(int page) { this.page = page; }
    public int getPageSize() { return pageSize; }
    public void setPageSize(int pageSize) { this.pageSize = pageSize; }
    public long getTotal() { return total; }
    public void setTotal(long total) { this.total = total; }

    public int pageCount() {
        return pageSize <= 0 ? 1 : (int) Math.max(1, (total + pageSize - 1) / pageSize);
    }
}
