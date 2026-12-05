package com.trax.eco.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.time.LocalDateTime;

@Entity
@Table(name = "COO_CustomsData")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CooCustomsData {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "Id")
    private Long id;

    @Column(name = "ImportDate")
    private LocalDateTime importDate;

    @PrePersist
    protected void onCreate() {
        importDate = LocalDateTime.now();
    }

    @Column(name = "STT", length = 500)
    private String stt;
    @Column(name = "Số TK", length = 500)
    private String sotk;
    @Column(name = "Ngày ĐK", length = 500)
    private String ngayk;
    @Column(name = "Mã loại hình", length = 500)
    private String maloaihinh;
    @Column(name = "Mã địa điểm đích", length = 500)
    private String maiaiemich;
    @Column(name = "Tên địa điểm đích cho vận chuyển bảo thuế", length = 500)
    private String teniaiemichchovanchuyenbaothue;
    @Column(name = "Địa điểm dỡ hàng", length = 500)
    private String iaiemdohang;
    @Column(name = "Mã hiệu PTVC", length = 500)
    private String mahieuptvc;
    @Column(name = "Ngày khởi hành vận chuyển", length = 500)
    private String ngaykhoihanhvanchuyen;
    @Column(name = "Ký hiệu và số hiệu bao bì", length = 500)
    private String kyhieuvasohieubaobi;
    @Column(name = "Tỷ giá thanh toán", length = 500)
    private String tygiathanhtoan;
    @Column(name = "Đơn vị tiền tệ", length = 500)
    private String onvitiente;
    @Column(name = "Số lượng kiện", length = 500)
    private String soluongkien;
    @Column(name = "Mã ĐVT kiện", length = 500)
    private String mavtkien;
    @Column(name = "Trọng lượng", length = 500)
    private String trongluong;
    @Column(name = "Mã ĐVT trọng lượng", length = 500)
    private String mavttrongluong;
    @Column(name = "Số quản lý nội bộ", length = 500)
    private String soquanlynoibo;
    @Column(name = "Điều kiện giá hóa đơn", length = 500)
    private String ieukiengiahoaon;
    @Column(name = "Ghi chú", length = 500)
    private String ghichu;
    @Column(name = "STT hàng", length = 500)
    private String stthang;
    @Column(name = "Mã NPL/SP", length = 500)
    private String manplsp;
    @Column(name = "Mã HS", length = 500)
    private String mahs;
    @Column(name = "Tên hàng", length = 500)
    private String tenhang;
    @Column(name = "Xuất xứ", length = 500)
    private String xuatxu;
    @Column(name = "Đơn giá", length = 500)
    private String ongia;
    @Column(name = "Đơn giá tính thuế", length = 500)
    private String ongiatinhthue;
    @Column(name = "Tổng số lượng", length = 500)
    private String tongsoluong;
    @Column(name = "Đơn vị tính", length = 500)
    private String onvitinh;
    @Column(name = "Tổng số lượng_1", length = 500)
    private String tongsoluong1;
    @Column(name = "Đơn vị tính_1", length = 500)
    private String onvitinh1;
    @Column(name = "Trị giá NT", length = 500)
    private String trigiant;
    @Column(name = "Tổng trị giá", length = 500)
    private String tongtrigia;
    @Column(name = "Mã biểu thuế", length = 500)
    private String mabieuthue;
    @Column(name = "Thuế suất XNK", length = 500)
    private String thuesuatxnk;
    @Column(name = "Tiền thuế XNK", length = 500)
    private String tienthuexnk;
    @Column(name = "Số tiền miễn thuế XNK", length = 500)
    private String sotienmienthuexnk;
    @Column(name = "Thuế suất TV", length = 500)
    private String thuesuattv;
    @Column(name = "Tiền thuế TV", length = 500)
    private String tienthuetv;
    @Column(name = "Thuế suất PB", length = 500)
    private String thuesuatpb;
    @Column(name = "Tiền thuế PB", length = 500)
    private String tienthuepb;
    @Column(name = "Thuế suất TTĐB", length = 500)
    private String thuesuatttb;
    @Column(name = "Tiền thuế TTĐB", length = 500)
    private String tienthuettb;
    @Column(name = "Thuế suất BVMT", length = 500)
    private String thuesuatbvmt;
    @Column(name = "Tiền thuế MT", length = 500)
    private String tienthuemt;
    @Column(name = "Thuế suất VA", length = 500)
    private String thuesuatva;
    @Column(name = "Tiền thuế VAT", length = 500)
    private String tienthuevat;
    @Column(name = "Tổng tiền thuế", length = 500)
    private String tongtienthue;
    @Column(name = "Mã doanh nghiệp", length = 500)
    private String madoanhnghiep;
    @Column(name = "Tên doanh nghiệp", length = 500)
    private String tendoanhnghiep;
    @Column(name = "Tên đối tác", length = 500)
    private String tenoitac;
    @Column(name = "Số hóa đơn", length = 500)
    private String sohoaon;
    @Column(name = "Ngày hóa đơn", length = 500)
    private String ngayhoaon;
    @Column(name = "Số hợp đồng", length = 500)
    private String sohopong;
    @Column(name = "Ngày hợp đồng", length = 500)
    private String ngayhopong;
}
