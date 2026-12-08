package com.myshortlink.admin.toolkit;

import com.myshortlink.admin.dto.resp.ShortLinkBatchCreateResponse;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

public final class ShortLinkBatchExcel {

    private ShortLinkBatchExcel() {
    }

    public static byte[] write(ShortLinkBatchCreateResponse batch) throws IOException {
        // XSSFWorkbook代表xlsx工作簿
        try (var workbook = new XSSFWorkbook(); var output = new ByteArrayOutputStream()) {
            // 在工作簿中创建第表"创建结果"来表示创建成功的短链接
            Sheet links = workbook.createSheet("创建结果");
            links.setColumnWidth(0, 40 * 256);
            links.setColumnWidth(1, 40 * 256);
            links.setColumnWidth(2, 80 * 256);
            writeRow(links.createRow(0), "标题", "短链接", "原始链接");
            int rowIndex = 1;
            for (ShortLinkBatchCreateResponse.Link link : batch.baseLinkInfos()) {
                writeRow(links.createRow(rowIndex++), link.describe(), link.fullShortUrl(), link.originUrl());
            }

            if (!batch.failures().isEmpty()) {
                // 如果创建失败的记录不为空则按需创建另一张"失败明细"表
                Sheet failures = workbook.createSheet("失败明细");
                failures.setColumnWidth(0, 12 * 256);
                failures.setColumnWidth(1, 64 * 256);
                writeRow(failures.createRow(0), "输入序号", "失败原因");
                rowIndex = 1;
                for (ShortLinkBatchCreateResponse.Failure failure : batch.failures()) {
                    Row row = failures.createRow(rowIndex++);
                    row.createCell(0).setCellValue(failure.index());
                    row.createCell(1).setCellValue(failure.message());
                }
            }
            // 将工作簿写入内存,返回字节流数组
            workbook.write(output);
            return output.toByteArray();
        }
    }

    private static void writeRow(Row row, String... values) {
        for (int i = 0; i < values.length; i++) {
            row.createCell(i).setCellValue(values[i]);
        }
    }
}
