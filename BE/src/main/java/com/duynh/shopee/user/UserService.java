package com.duynh.shopee.user;

import java.util.List;

import com.duynh.shopee.common.PagedResponse;
import com.duynh.shopee.exception.FieldValidationException;
import com.duynh.shopee.exception.NotFoundException;
import com.duynh.shopee.storage.ImageStorageService;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserService {
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final ApplicationEventPublisher eventPublisher;
    private final ImageStorageService imageStorage;

    public UserService(UserRepository userRepository, PasswordEncoder passwordEncoder,
            ApplicationEventPublisher eventPublisher, ImageStorageService imageStorage) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.eventPublisher = eventPublisher;
        this.imageStorage = imageStorage;
    }

    @Transactional(readOnly = true)
    public UserResponse getMe(String email) {
        return UserResponse.from(getEntityByEmail(email));
    }

    @Transactional
    public UserResponse updateMe(String email, UpdateProfileRequest request) {
        User user = getEntityByEmail(email);

        // Đổi mật khẩu làm trước: nếu mật khẩu hiện tại sai thì ném lỗi ngay,
        // không để rơi vào cảnh profile đã đổi mà mật khẩu thì không.
        if (request.newPassword() != null) {
            changePassword(user, request.password(), request.newPassword());
        }

        if (request.name() != null) {
            user.setName(request.name());
        }
        if (request.phone() != null) {
            user.setPhone(request.phone());
        }
        if (request.address() != null) {
            user.setAddress(request.address());
        }
        if (request.dateOfBirth() != null) {
            user.setDateOfBirth(request.dateOfBirth());
        }
        boolean pendingAvatar = false;
        if (request.avatar() != null && !request.avatar().equals(user.getAvatar())) {
            pendingAvatar = imageStorage.verify(request.avatar(), "avatar");
            user.setAvatar(request.avatar());
        }

        // saveAndFlush chứ không phải save: @LastModifiedDate được điền trong callback
        // @PreUpdate, mà callback đó chỉ chạy lúc Hibernate flush. save() thuần chỉ
        // đánh dấu
        // entity là bẩn và hoãn flush tới lúc commit — tức là SAU khi method này
        // return, nên
        // DTO dựng ra sẽ mang updatedAt cũ dù DB đã ghi đúng. flush() ép ghi ngay để
        // entity
        // trong bộ nhớ và bản ghi dưới DB khớp nhau tại thời điểm dựng response.
        UserResponse response = UserResponse.from(userRepository.saveAndFlush(user));
        if (pendingAvatar) {
            imageStorage.markAttached(List.of(request.avatar()));
        }
        return response;
    }

    private void changePassword(User user, String currentPassword, String newPassword) {
        if (currentPassword == null) {
            throw new FieldValidationException("password", "Vui lòng nhập mật khẩu hiện tại");
        }
        if (!passwordEncoder.matches(currentPassword, user.getPassword())) {
            throw new FieldValidationException("password", "Mật khẩu không đúng");
        }
        user.setPassword(passwordEncoder.encode(newPassword));
        eventPublisher.publishEvent(new PasswordChangedEvent(user.getId()));
    }

    /**
     * Token đã qua được filter nên email chắc chắn hợp lệ; nhánh này chỉ xảy ra khi
     * tài khoản
     * bị xoá trong lúc token cũ vẫn còn hạn. Trả 404 chứ không 401: người gọi đã
     * xác thực xong,
     * thứ không tìm thấy là bản ghi.
     */
    public User getEntityByEmail(String email) {
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new NotFoundException("Không tìm thấy người dùng"));
    }

    @Transactional(readOnly = true)
    public PagedResponse<UserResponse> getAllUsers(UserQuery q) {
        Sort sort = Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id")); // mới → cũ
        Pageable pageable = PageRequest.of(q.page() - 1, q.limit(), sort); // Spring đếm từ trang 0

        Page<User> users = userRepository.findAll(pageable);
        return PagedResponse.from(users.map(UserResponse::from));
    }
}
