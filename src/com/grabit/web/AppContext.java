package com.grabit.web;

import com.grabit.db.Database;
import com.grabit.io.BackupService;
import com.grabit.io.EventLog;
import com.grabit.io.ReceiptWriter;
import com.grabit.service.AnalyticsService;
import com.grabit.service.AnnouncementService;
import com.grabit.service.FeedbackService;
import com.grabit.service.KitchenService;
import com.grabit.service.MenuService;
import com.grabit.service.OrderService;
import com.grabit.service.StaffAuth;

import java.nio.file.Path;

/** Everything the web layer needs, wired once in Main. A record is a plain holder of final fields. */
public record AppContext(String college, Database db, MenuService menu, OrderService orders, KitchenService kitchen,
                         AnalyticsService analytics, FeedbackService feedback, AnnouncementService announcements,
                         StaffAuth staff, BackupService backups, ReceiptWriter receipts, EventLog log,
                         Path exportDir) { }
