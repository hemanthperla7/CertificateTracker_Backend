package com.project.service;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.project.dto.CertificationRequestDto;
import com.project.dto.CertificationResponseDto;
import com.project.dto.NotificationBulkRequestDto;
import com.project.dto.NotificationRequestDto;
import com.project.dto.NotificationResponseDto;
import com.project.exception.ResourceNotFoundException;
import com.project.model.DeliveryChannel;
import com.project.model.Notification;
import com.project.model.User;
import com.project.repo.NotificationRepository;
import com.project.repo.UserRepository;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

@Service
@RequiredArgsConstructor
public class NotificationServiceImpl implements NotificationService {

    private static final Logger logger = LoggerFactory.getLogger(NotificationServiceImpl.class);
    
    private final NotificationRepository notificationRepository;
    private final UserRepository userRepository;
    private final EmailService emailService;

    // 🔁 WRAPPER → uses core method
    @Override
    public void createNotification(Long userId, String message) {

        NotificationRequestDto dto = new NotificationRequestDto();
        dto.setUserId(userId);
        dto.setMessage(message);
        dto.setChannel("IN_APP");

        sendNotification(dto); // ✅ reuse core logic
    }

    // 🔁 WRAPPER → uses core method
    @Override
    public void sendEmailToUser(Long userId, String subject, String message) {

        NotificationRequestDto dto = new NotificationRequestDto();
        dto.setUserId(userId);
        dto.setTitle(subject);
        dto.setMessage(message);
        dto.setChannel("EMAIL");

        sendNotification(dto); // ✅ reuse core logic
    }

 
    @Override
    public List<NotificationResponseDto> getUserNotifications(Long userId) {

        return notificationRepository
                .findByUserId(userId, PageRequest.of(0, 10, Sort.by("createdAt").descending()))
                .stream()
                .map(n -> NotificationResponseDto.builder()
                        .id(n.getId())
                        .title(n.getTitle())
                        .message(n.getMessage())
                        .isRead(n.isRead())
                        .createdAt(n.getCreatedAt())
                        .senderId(n.getSenderId())
                        .channel(n.getChannel() != null ? n.getChannel().name() : "IN_APP")
                        .build())
                .toList();
    }

    @Override
    public void markAsRead(Long id) {

        Notification n = notificationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Notification not found"));

        n.setRead(true);
        notificationRepository.save(n);
    }

    @Override
    public void deleteNotification(Long id) {

        if (!notificationRepository.existsById(id)) {
            throw new ResourceNotFoundException("Notification not found");
        }

        notificationRepository.deleteById(id);
    }

    // ❌ keep as-is (separate service later if needed)
    public CertificationResponseDto addCertification(CertificationRequestDto dto) {
        return null;
    }

    // 🔥 CORE METHOD (ALL LOGIC HERE)
    @Override
    public Map<String, Object> sendNotification(NotificationRequestDto dto) {

        User user = userRepository.findById(dto.getUserId())
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        // ✅ Resolve channel safely
        DeliveryChannel channel;
        try {
            channel = dto.getChannel() == null
                    ? DeliveryChannel.IN_APP
                    : DeliveryChannel.valueOf(dto.getChannel().toUpperCase());
        } catch (Exception e) {
            logger.error("❌ Invalid channel type: " + dto.getChannel());
            throw new RuntimeException("Invalid channel type");
        }

        // ✅ Build final message
        String finalMessage = (dto.getTitle() != null && !dto.getTitle().isEmpty())
                ? dto.getTitle() + ": " + dto.getMessage()
                : dto.getMessage();

        // ✅ Save notification (always save, regardless of email status)
        Notification notification = Notification.builder()
                .user(user)
                .title(dto.getTitle())
                .message(finalMessage)
                .senderId(dto.getSenderId())
                .channel(channel)
                .isRead(false)
                .createdAt(LocalDateTime.now())
                .build();

        notificationRepository.save(notification);
        logger.info("✅ Notification saved to database. ID: " + notification.getId());

        boolean emailSent = false;

        // ✅ Send email (non-blocking, errors logged not thrown)
        if (channel == DeliveryChannel.EMAIL) {
            try {
                // ✅ Validate email address
                if (user.getEmail() == null || user.getEmail().isEmpty()) {
                    logger.warn("⚠️ User " + user.getId() + " has no email address. Email not sent.");
                } else {
                    String body = "Hello " + (user.getName() != null ? user.getName() : "User") + ",\n\n" +
                            finalMessage + "\n\nRegards,\nAdmin Team";

                    logger.info("📧 Attempting to send email to: " + user.getEmail());
                    emailService.sendEmail(user.getEmail(), dto.getTitle() != null ? dto.getTitle() : "Notification", body);
                    emailSent = true;
                    logger.info("✅ Email sent successfully to: " + user.getEmail());
                }
            } catch (Exception e) {
                logger.error("❌ Failed to send email to " + user.getEmail() + ": " + e.getMessage(), e);
                // ✅ DO NOT RETHROW - notification is already saved, email failure shouldn't block it
                emailSent = false;
            }
        }

        Map<String, Object> response = new HashMap<>();
        response.put("success", true);
        response.put("notificationId", notification.getId());
        response.put("emailSent", emailSent);
        response.put("message", "Notification processed successfully");

        return response;
    }

    @Override
    public Map<String, Object> sendBulkNotification(NotificationBulkRequestDto dto) {

        // ✅ SAFETY CHECK (VERY IMPORTANT)
        if (dto.getUserIds() == null || dto.getUserIds().isEmpty()) {
            logger.error("❌ userIds list is null or empty");
            throw new RuntimeException("userIds cannot be null or empty");
        }

        int successCount = 0;
        int failCount = 0;
        StringBuilder failedUserIds = new StringBuilder();

        for (Long userId : dto.getUserIds()) {

            if (userId == null) {
                logger.warn("⚠️ Skipping null user ID");
                continue;
            }

            try {
                NotificationRequestDto singleDto = new NotificationRequestDto();
                singleDto.setUserId(userId);
                singleDto.setTitle(dto.getTitle());
                singleDto.setMessage(dto.getMessage());
                singleDto.setChannel(dto.getChannel());
                singleDto.setSenderId(dto.getSenderId());

                sendNotification(singleDto);
                successCount++;
                logger.info("✅ Notification sent to user: " + userId);
            } catch (Exception e) {
                failCount++;
                failedUserIds.append(userId).append(", ");
                logger.error("❌ Failed to send notification to user " + userId + ": " + e.getMessage());
            }
        }

        Map<String, Object> response = new HashMap<>();
        response.put("success", true);
        response.put("totalRequested", dto.getUserIds().size());
        response.put("successCount", successCount);
        response.put("failCount", failCount);
        if (failCount > 0) {
            response.put("failedUserIds", failedUserIds.toString().replaceAll(", $", ""));
        }

        logger.info("📊 Bulk notification summary - Success: " + successCount + ", Failed: " + failCount);
        return response;
    }
}
