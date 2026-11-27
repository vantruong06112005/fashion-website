package iuh.fit.fashionwebsite.service.returns.impl;

import iuh.fit.fashionwebsite.dto.request.ReturnRequestBankAccountRequest;
import iuh.fit.fashionwebsite.dto.request.ReturnRequestConfirmPlanRequest;
import iuh.fit.fashionwebsite.dto.request.ReturnRequestCreationRequest;
import iuh.fit.fashionwebsite.dto.request.ReturnRequestItemRequest;
import iuh.fit.fashionwebsite.dto.request.ReturnRequestUpdateRequest;
import iuh.fit.fashionwebsite.dto.request.shipping.GhnOrderCreationRequest;
import iuh.fit.fashionwebsite.dto.response.ReturnRequestResponse;
import iuh.fit.fashionwebsite.entity.Order;
import iuh.fit.fashionwebsite.entity.OrderItem;
import iuh.fit.fashionwebsite.entity.ReturnRequest;
import iuh.fit.fashionwebsite.entity.ReturnRequestImage;
import iuh.fit.fashionwebsite.entity.ReturnRequestItem;
import iuh.fit.fashionwebsite.entity.User;
import iuh.fit.fashionwebsite.entity.UserAddress;
import iuh.fit.fashionwebsite.enums.OrderStatus;
import iuh.fit.fashionwebsite.enums.ReturnRequestStatus;
import iuh.fit.fashionwebsite.enums.ShippingProvider;
import iuh.fit.fashionwebsite.exception.AppException;
import iuh.fit.fashionwebsite.exception.returns.ReturnRequestErrorCode;
import iuh.fit.fashionwebsite.mapper.ReturnRequestMapper;
import iuh.fit.fashionwebsite.repository.OrderItemRepository;
import iuh.fit.fashionwebsite.repository.OrderRepository;
import iuh.fit.fashionwebsite.repository.ReturnRequestItemRepository;
import iuh.fit.fashionwebsite.repository.ReturnRequestRepository;
import iuh.fit.fashionwebsite.repository.UserAddressRepository;
import iuh.fit.fashionwebsite.service.returns.ReturnBankCatalog;
import iuh.fit.fashionwebsite.service.returns.ReturnRefundCalculator;
import iuh.fit.fashionwebsite.service.returns.ReturnRequestCreatedEvent;
import iuh.fit.fashionwebsite.service.returns.ReturnRequestImageService;
import iuh.fit.fashionwebsite.service.returns.ReturnRequestService;
import iuh.fit.fashionwebsite.service.returns.ReturnRequestShippingService;
import iuh.fit.fashionwebsite.service.returns.ReturnRequestStatusChangedEvent;
import iuh.fit.fashionwebsite.service.user.UserService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Lớp cài đặt nghiệp vụ Trả hàng & Hoàn tiền phía Khách hàng (Giai đoạn 1 & 2).
 * Đảm bảo kiểm tra quyền sở hữu (chống IDOR), hạn 7 ngày sau giao, số lượng còn lại,
 * khóa bi quan chống xung đột đồng thời và đồng bộ dọn ảnh Cloudinary theo Transaction.
 */
@Service
@Validated
@Slf4j
public class ReturnRequestServiceImpl implements ReturnRequestService {

    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final ReturnRequestRepository returnRequestRepository;
    private final ReturnRequestItemRepository returnRequestItemRepository;
    private final UserAddressRepository userAddressRepository;
    private final ReturnRequestMapper returnRequestMapper;
    private final UserService userService;
    private final Clock returnRequestClock;
    private final ReturnRequestImageService returnRequestImageService;
    private final ApplicationEventPublisher eventPublisher;
    private final ReturnRequestShippingService returnRequestShippingService;
    private final ReturnRefundCalculator returnRefundCalculator;
    private final TransactionTemplate transactionTemplate;

    /**
     * Constructor tương thích ngược phục vụ unit test không cần mock {@link ReturnRequestShippingService}.
     */
    public ReturnRequestServiceImpl(
            OrderRepository orderRepository,
            OrderItemRepository orderItemRepository,
            ReturnRequestRepository returnRequestRepository,
            ReturnRequestItemRepository returnRequestItemRepository,
            UserAddressRepository userAddressRepository,
            ReturnRequestMapper returnRequestMapper,
            UserService userService,
            Clock returnRequestClock,
            ReturnRequestImageService returnRequestImageService,
            ApplicationEventPublisher eventPublisher) {
        this(
                orderRepository,
                orderItemRepository,
                returnRequestRepository,
                returnRequestItemRepository,
                userAddressRepository,
                returnRequestMapper,
                userService,
                returnRequestClock,
                returnRequestImageService,
                eventPublisher,
                null,
                new ReturnRefundCalculator()
        );
    }

    /**
     * Constructor tương thích ngược phục vụ unit test không cần inject {@link ReturnRefundCalculator}.
     */
    public ReturnRequestServiceImpl(
            OrderRepository orderRepository,
            OrderItemRepository orderItemRepository,
            ReturnRequestRepository returnRequestRepository,
            ReturnRequestItemRepository returnRequestItemRepository,
            UserAddressRepository userAddressRepository,
            ReturnRequestMapper returnRequestMapper,
            UserService userService,
            Clock returnRequestClock,
            ReturnRequestImageService returnRequestImageService,
            ApplicationEventPublisher eventPublisher,
            ReturnRequestShippingService returnRequestShippingService) {
        this(
                orderRepository,
                orderItemRepository,
                returnRequestRepository,
                returnRequestItemRepository,
                userAddressRepository,
                returnRequestMapper,
                userService,
                returnRequestClock,
                returnRequestImageService,
                eventPublisher,
                returnRequestShippingService,
                new ReturnRefundCalculator(),
                null
        );
    }

    /**
     * Constructor tương thích ngược phục vụ unit test không cần {@link TransactionTemplate}.
     */
    public ReturnRequestServiceImpl(
            OrderRepository orderRepository,
            OrderItemRepository orderItemRepository,
            ReturnRequestRepository returnRequestRepository,
            ReturnRequestItemRepository returnRequestItemRepository,
            UserAddressRepository userAddressRepository,
            ReturnRequestMapper returnRequestMapper,
            UserService userService,
            Clock returnRequestClock,
            ReturnRequestImageService returnRequestImageService,
            ApplicationEventPublisher eventPublisher,
            ReturnRequestShippingService returnRequestShippingService,
            ReturnRefundCalculator returnRefundCalculator) {
        this(
                orderRepository,
                orderItemRepository,
                returnRequestRepository,
                returnRequestItemRepository,
                userAddressRepository,
                returnRequestMapper,
                userService,
                returnRequestClock,
                returnRequestImageService,
                eventPublisher,
                returnRequestShippingService,
                returnRefundCalculator,
                null
        );
    }

    /**
     * Constructor chính tiêm đầy đủ phụ thuộc (bao gồm dịch vụ hủy/xem trước cước GHN, bộ tính tiền hoàn và TransactionTemplate).
     */
    @Autowired
    public ReturnRequestServiceImpl(
            OrderRepository orderRepository,
            OrderItemRepository orderItemRepository,
            ReturnRequestRepository returnRequestRepository,
            ReturnRequestItemRepository returnRequestItemRepository,
            UserAddressRepository userAddressRepository,
            ReturnRequestMapper returnRequestMapper,
            UserService userService,
            Clock returnRequestClock,
            ReturnRequestImageService returnRequestImageService,
            ApplicationEventPublisher eventPublisher,
            ReturnRequestShippingService returnRequestShippingService,
            ReturnRefundCalculator returnRefundCalculator,
            TransactionTemplate transactionTemplate) {
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.returnRequestRepository = returnRequestRepository;
        this.returnRequestItemRepository = returnRequestItemRepository;
        this.userAddressRepository = userAddressRepository;
        this.returnRequestMapper = returnRequestMapper;
        this.userService = userService;
        this.returnRequestClock = returnRequestClock;
        this.returnRequestImageService = returnRequestImageService;
        this.eventPublisher = eventPublisher;
        this.returnRequestShippingService = returnRequestShippingService;
        this.returnRefundCalculator = returnRefundCalculator == null
                ? new ReturnRefundCalculator()
                : returnRefundCalculator;
        this.transactionTemplate = transactionTemplate;
    }

    /**
     * Chức năng: Tạo yêu cầu trả hàng mới từ request JSON (không kèm tệp ảnh).
     *
     * @param request DTO chứa thông tin đơn hàng, lý do trả, danh sách món hàng và STK (tùy chọn).
     * @return {@link ReturnRequestResponse} thông tin phiếu trả hàng vừa được tạo.
     */
    @Override
    public ReturnRequestResponse createReturnRequest(ReturnRequestCreationRequest request) {
        // Ủy quyền về hàm dùng chung với danh sách ảnh rỗng để tránh lặp lại logic nghiệp vụ.
        return createReturnRequest(request, List.of());
    }

    /**
     * Chức năng: Tạo yêu cầu trả hàng mới kèm upload ảnh minh chứng (nếu có).
     *
     * @param request DTO chứa thông tin yêu cầu trả hàng.
     * @param images  Danh sách tệp ảnh minh chứng do khách hàng gửi lên (có thể null hoặc rỗng nếu đổi ý).
     * @return {@link ReturnRequestResponse} thông tin phiếu trả hàng đã lưu kèm danh sách ảnh và sản phẩm.
     */
    @Override
    public ReturnRequestResponse createReturnRequest(ReturnRequestCreationRequest request, List<MultipartFile> images) {
        SavedReturnDraft draft = executeInTransaction(() -> createReturnRequestInTransaction(request, images));
        return resolveAndPersistEstimatedShippingFee(draft);
    }

    private SavedReturnDraft createReturnRequestInTransaction(
            ReturnRequestCreationRequest request,
            List<MultipartFile> images) {
        User currentUser = userService.getCurrentUserEntity();
        // Cùng một lỗi cho đơn không tồn tại và đơn của người khác để không lộ thông tin.
        Order order = orderRepository.findOwnedOrderForReturn(request.getOrderId(), currentUser.getId())
                .orElseThrow(() -> new AppException(ReturnRequestErrorCode.ORDER_NOT_AVAILABLE));
        checkDeliveryTime(order);

        // Chặn client tự truyền URL ảnh thô qua JSON; ảnh bắt buộc phải đi qua multipart để kiểm tra nội dung thật.
        if (request.getImageUrls() != null && !request.getImageUrls().isEmpty()) {
            throw new AppException(ReturnRequestErrorCode.IMAGE_UPLOAD_REQUIRED);
        }
        List<MultipartFile> files = images == null ? List.of() : images;
        returnRequestImageService.validate(files);
        // Bắt buộc có ít nhất 1 ảnh minh chứng cho mọi lý do trả hàng (Hàng lỗi, Giao sai và Đổi ý).
        if (files.isEmpty()) {
            throw new AppException(ReturnRequestErrorCode.IMAGES_REQUIRED);
        }

        // Kiểm tra tất cả sản phẩm xin trả trước khi upload ảnh để tránh tốn tài nguyên upload khi dữ liệu sai.
        Map<Long, OrderItem> orderItems = validateRequestedItems(order.getId(), request.getItems(), null);
        ReturnBankCatalog.validateBankAccountNumber(request.getBankName(), request.getAccountNumber());

        ReturnRequest returnRequest = returnRequestMapper.toReturnRequest(request);
        returnRequest.setUser(currentUser);
        returnRequest.setOrder(order);
        returnRequest.setReturnCode(generateReturnCode());
        // Chốt snapshot địa chỉ & liên hệ lấy hàng trước khi upload ảnh để chặn sớm nếu pickupAddressId không hợp lệ/thiếu dữ liệu.
        applyPickupAddressForCreate(returnRequest, order, currentUser, request);
        returnRequest.setImages(returnRequestMapper.toReturnRequestImages(returnRequestImageService.upload(files)));
        // Gán quan hệ hai chiều và lưu snapshot biến thể cũ (oldVariant) phục vụ bước nhập lại kho sau kiểm định.
        for (int index = 0; index < request.getItems().size(); index++) {
            OrderItem orderItem = orderItems.get(request.getItems().get(index).getOrderItemId());
            ReturnRequestItem returnItem = returnRequest.getItems().get(index);
            returnItem.setReturnRequest(returnRequest);
            returnItem.setOrderItem(orderItem);
            returnItem.setOldVariant(orderItem.getProductVariant());
        }
        for (var image : returnRequest.getImages()) {
            image.setReturnRequest(returnRequest);
        }
        applyProvisionalRefundAmounts(order, returnRequest);
        applyInitialShippingFeePolicy(returnRequest);

        // Cascade lưu phiếu, dòng hàng và ảnh trong cùng giao dịch; có lỗi thì rollback.
        ReturnRequest savedRequest = returnRequestRepository.save(returnRequest);
        // Phát sự kiện để module Thông báo xử lý bất đồng bộ sau khi transaction DB commit thành công.
        eventPublisher.publishEvent(new ReturnRequestCreatedEvent(currentUser.getId(),
                savedRequest.getId(), savedRequest.getReturnCode()));
        return buildSavedDraft(savedRequest, currentUser.getId());
    }

    /**
     * Chức năng: Lấy danh sách phiếu trả hàng của chính khách hàng đang đăng nhập (có phân trang).
     *
     * @param pageable Đối tượng chứa số trang, kích thước trang và hướng sắp xếp.
     * @return Trang dữ liệu {@link Page}&lt;{@link ReturnRequestResponse}&gt; của khách hàng.
     */
    @Override
    @Transactional(readOnly = true)
    public Page<ReturnRequestResponse> getMyReturnRequests(Pageable pageable) {
        User currentUser = userService.getCurrentUserEntity();
        return returnRequestRepository.findByUserId(currentUser.getId(), pageable)
                .map(returnRequestMapper::toReturnRequestResponse);
    }

    /**
     * Chức năng: Lấy chi tiết một phiếu trả hàng theo ID nếu thuộc quyền sở hữu của khách hàng hiện tại.
     *
     * @param id Mã ID phiếu trả hàng cần xem.
     * @return {@link ReturnRequestResponse} chi tiết phiếu trả hàng.
     */
    @Override
    @Transactional(readOnly = true)
    public ReturnRequestResponse getMyReturnRequestById(Long id) {
        User currentUser = userService.getCurrentUserEntity();
        ReturnRequest returnRequest = returnRequestRepository.findByIdAndUserId(id, currentUser.getId())
                .orElseThrow(() -> new AppException(ReturnRequestErrorCode.RETURN_REQUEST_NOT_FOUND));
        // Kiểm tra chéo thêm lần nữa để bảo đảm tuyệt đối không rò rỉ dữ liệu người dùng khác.
        if (returnRequest.getUser() == null || !Objects.equals(returnRequest.getUser().getId(), currentUser.getId())) {
            throw new AppException(ReturnRequestErrorCode.RETURN_REQUEST_NOT_FOUND);
        }
        return returnRequestMapper.toReturnRequestResponse(returnRequest);
    }

    /**
     * Chức năng: Cập nhật thông tin phiếu trả hàng bằng JSON (giữ nguyên bộ ảnh hiện có).
     *
     * @param id      Mã ID phiếu trả hàng cần sửa.
     * @param request DTO chứa thông tin lý do, sản phẩm và ngân hàng mới.
     * @return {@link ReturnRequestResponse} thông tin phiếu sau khi lưu.
     */
    @Override
    public ReturnRequestResponse updateReturnRequest(Long id, ReturnRequestUpdateRequest request) {
        return updateReturnRequest(id, request, List.of());
    }

    /**
     * Chức năng: Cập nhật thông tin phiếu trả hàng và thay thế bộ ảnh minh chứng nếu khách gửi ảnh mới.
     *
     * @param id      Mã ID phiếu trả hàng cần sửa.
     * @param request DTO chứa lý do, danh sách sản phẩm và thông tin ngân hàng cập nhật.
     * @param images  Danh sách tệp ảnh mới (nếu rỗng hoặc null thì giữ nguyên ảnh cũ).
     * @return {@link ReturnRequestResponse} thông tin phiếu sau khi cập nhật.
     */
    @Override
    public ReturnRequestResponse updateReturnRequest(Long id, ReturnRequestUpdateRequest request, List<MultipartFile> images) {
        SavedReturnDraft draft = executeInTransaction(() -> updateReturnRequestInTransaction(id, request, images));
        return resolveAndPersistEstimatedShippingFee(draft);
    }

    private SavedReturnDraft updateReturnRequestInTransaction(
            Long id,
            ReturnRequestUpdateRequest request,
            List<MultipartFile> images) {
        User currentUser = userService.getCurrentUserEntity();
        // Khóa bi quan dòng phiếu trả hàng trước khi kiểm tra trạng thái để tránh sửa cùng lúc với lúc shop duyệt.
        ReturnRequest returnRequest = getLockedOwnedReturnRequest(id, currentUser.getId());
        if (returnRequest.getStatus() != ReturnRequestStatus.PENDING_APPROVAL) {
            throw new AppException(ReturnRequestErrorCode.RETURN_NOT_EDITABLE);
        }

        Order order = orderRepository.findOwnedOrderForReturn(returnRequest.getOrder().getId(), currentUser.getId())
                .orElseThrow(() -> new AppException(ReturnRequestErrorCode.ORDER_NOT_AVAILABLE));
        if (order.getOrderStatus() != OrderStatus.DELIVERED) {
            throw new AppException(ReturnRequestErrorCode.ORDER_NOT_DELIVERED);
        }

        if (request.getImageUrls() != null && !request.getImageUrls().isEmpty()) {
            throw new AppException(ReturnRequestErrorCode.IMAGE_UPLOAD_REQUIRED);
        }
        List<MultipartFile> files = images == null ? List.of() : images;
        returnRequestImageService.validate(files);

        List<ReturnRequestImage> existingImages = returnRequest.getImages() == null
                ? List.of()
                : new ArrayList<>(returnRequest.getImages());
        boolean selectiveImageMode = request.getRetainedImageUrls() != null;
        List<ReturnRequestImage> retainedImages = List.of();
        if (selectiveImageMode) {
            retainedImages = resolveRetainedImages(existingImages, request.getRetainedImageUrls());
        }

        // Nếu bật giữ ảnh chọn lọc thì tổng số ảnh = ảnh giữ lại + ảnh mới; ngược lại giữ hành vi cũ (ảnh mới thay hết hoặc giữ nguyên ảnh cũ).
        int effectiveImageCount = selectiveImageMode
                ? retainedImages.size() + files.size()
                : (!files.isEmpty() ? files.size() : existingImages.size());
        if (effectiveImageCount > 5) {
            throw new AppException(ReturnRequestErrorCode.TOO_MANY_IMAGES);
        }
        if (effectiveImageCount == 0) {
            throw new AppException(ReturnRequestErrorCode.IMAGES_REQUIRED);
        }

        // Truyền returnRequest.getId() vào tham số loại trừ để không tự tính trùng số lượng của chính phiếu đang sửa.
        Map<Long, OrderItem> orderItems = validateRequestedItems(order.getId(), request.getItems(), returnRequest.getId());

        returnRequest.setReason(request.getReason());
        returnRequest.setReasonDetail(request.getReasonDetail());
        if (request.getBankName() != null) {
            returnRequest.setBankName(request.getBankName());
        }
        if (request.getAccountNumber() != null) {
            returnRequest.setAccountNumber(request.getAccountNumber());
        }
        if (request.getAccountHolderName() != null) {
            returnRequest.setAccountHolderName(request.getAccountHolderName());
        }
        ReturnBankCatalog.validateBankAccountNumber(returnRequest.getBankName(), returnRequest.getAccountNumber());
        // Cập nhật địa chỉ/liên hệ lấy hàng (nếu khách có truyền mới) trước khi tải ảnh mới lên Cloudinary.
        applyPickupAddressForUpdate(returnRequest, currentUser, request);

        List<ReturnRequestItem> updatedItems = returnRequestMapper.toReturnRequestItems(request.getItems());
        for (int index = 0; index < request.getItems().size(); index++) {
            OrderItem orderItem = orderItems.get(request.getItems().get(index).getOrderItemId());
            ReturnRequestItem returnItem = updatedItems.get(index);
            returnItem.setReturnRequest(returnRequest);
            returnItem.setOrderItem(orderItem);
            returnItem.setOldVariant(orderItem.getProductVariant());
        }
        // Dùng clear() + addAll() trên collection sẵn có để Hibernate kích hoạt orphanRemoval xóa sạch dòng cũ thay vì gán tham chiếu mới.
        if (returnRequest.getItems() == null) {
            returnRequest.setItems(new ArrayList<>(updatedItems));
        } else {
            returnRequest.getItems().clear();
            returnRequest.getItems().addAll(updatedItems);
        }
        applyProvisionalRefundAmounts(order, returnRequest);
        applyInitialShippingFeePolicy(returnRequest);

        List<String> oldImageUrls = List.of();
        if (selectiveImageMode) {
            List<ReturnRequestImage> nextImages = new ArrayList<>(retainedImages);
            if (!files.isEmpty()) {
                List<ReturnRequestImage> newImages = returnRequestMapper.toReturnRequestImages(returnRequestImageService.upload(files));
                for (ReturnRequestImage image : newImages) {
                    image.setReturnRequest(returnRequest);
                }
                nextImages.addAll(newImages);
            }
            java.util.Set<String> keptUrlSet = new java.util.HashSet<>();
            for (ReturnRequestImage kept : retainedImages) {
                keptUrlSet.add(kept.getImageUrl());
            }
            oldImageUrls = existingImages.stream()
                    .map(ReturnRequestImage::getImageUrl)
                    .filter(url -> !keptUrlSet.contains(url))
                    .toList();
            if (returnRequest.getImages() == null) {
                returnRequest.setImages(new ArrayList<>(nextImages));
            } else {
                returnRequest.getImages().clear();
                returnRequest.getImages().addAll(nextImages);
            }
        } else if (!files.isEmpty()) {
            // Lưu lại URL ảnh cũ trước khi thay mới để chỉ xóa trên Cloudinary sau khi DB đã lưu thành công.
            oldImageUrls = existingImages.stream().map(ReturnRequestImage::getImageUrl).toList();
            List<ReturnRequestImage> newImages = returnRequestMapper.toReturnRequestImages(returnRequestImageService.upload(files));
            for (ReturnRequestImage image : newImages) {
                image.setReturnRequest(returnRequest);
            }
            if (returnRequest.getImages() == null) {
                returnRequest.setImages(new ArrayList<>(newImages));
            } else {
                returnRequest.getImages().clear();
                returnRequest.getImages().addAll(newImages);
            }
        }

        ReturnRequest savedRequest = returnRequestRepository.save(returnRequest);
        if (!oldImageUrls.isEmpty()) {
            returnRequestImageService.deleteOldImagesAfterCommit(oldImageUrls);
        }
        return buildSavedDraft(savedRequest, currentUser.getId());
    }

    /**
     * Chức năng: Khách hàng tự hủy phiếu trả hàng trước khi kiện hàng được bàn giao cho đơn vị vận chuyển.
     *
     * @param id Mã ID phiếu trả hàng cần hủy.
     * @return {@link ReturnRequestResponse} phiếu đã được chuyển sang trạng thái CANCELLED.
     */
    @Override
    @Transactional
    public ReturnRequestResponse cancelReturnRequest(Long id) {
        User currentUser = userService.getCurrentUserEntity();
        ReturnRequest returnRequest = getLockedOwnedReturnRequest(id, currentUser.getId());
        if (returnRequest.getStatus() == ReturnRequestStatus.CANCELLED) {
            throw new AppException(ReturnRequestErrorCode.RETURN_ALREADY_CANCELLED);
        }
        // Nếu đã duyệt (WAITING_FOR_RETURN_DELIVERY) nhưng đã bàn giao hàng cho shipper (handedOverAt != null) thì khóa quyền tự hủy.
        if (returnRequest.getStatus() == ReturnRequestStatus.WAITING_FOR_RETURN_DELIVERY
                && returnRequest.getHandedOverAt() != null) {
            throw new AppException(ReturnRequestErrorCode.RETURN_ALREADY_HANDED_OVER);
        }
        if (returnRequest.getStatus() != ReturnRequestStatus.PENDING_APPROVAL
                && returnRequest.getStatus() != ReturnRequestStatus.WAITING_FOR_RETURN_DELIVERY) {
            throw new AppException(ReturnRequestErrorCode.RETURN_CANNOT_BE_CANCELLED);
        }

        boolean wasWaitingForDelivery = returnRequest.getStatus() == ReturnRequestStatus.WAITING_FOR_RETURN_DELIVERY;
        String trackingCodeToCancel = returnRequest.getReturnTrackingCode();
        ShippingProvider shippingProvider = returnRequest.getReturnShippingProvider();

        LocalDateTime now = LocalDateTime.now(returnRequestClock);
        returnRequest.setStatus(ReturnRequestStatus.CANCELLED);
        returnRequest.setResolvedAt(now);
        returnRequest.setCompletedAt(now);
        ReturnRequest savedRequest = returnRequestRepository.save(returnRequest);

        if (wasWaitingForDelivery
                && shippingProvider == ShippingProvider.GHN
                && trackingCodeToCancel != null
                && !trackingCodeToCancel.isBlank()
                && returnRequestShippingService != null) {
            returnRequestShippingService.cancelReturnPickupOrderIfPresent(
                    trackingCodeToCancel,
                    savedRequest.getReturnCode()
            );
        }

        publishCustomerActionEvent(
                savedRequest,
                "CUSTOMER_CANCELLED",
                "Khách hàng đã chủ động hủy phiếu trả hàng #" + savedRequest.getReturnCode() + ".",
                now
        );
        return returnRequestMapper.toReturnRequestResponse(savedRequest);
    }

    /**
     * Chức năng: Khách hàng cung cấp hoặc cập nhật tài khoản ngân hàng nhận tiền hoàn.
     * Tự động chuyển trạng thái sang WAITING_REFUND nếu phiếu đã kiểm định xong và thỏa đủ các điều kiện hoàn tiền.
     *
     * @param id      Mã ID phiếu trả hàng.
     * @param request DTO chứa 3 thông tin ngân hàng: tên ngân hàng, số tài khoản, tên chủ tài khoản.
     * @return {@link ReturnRequestResponse} thông tin phiếu sau khi cập nhật STK.
     */
    @Override
    @Transactional
    public ReturnRequestResponse provideBankAccount(Long id, ReturnRequestBankAccountRequest request) {
        User currentUser = userService.getCurrentUserEntity();
        ReturnRequest returnRequest = getLockedOwnedReturnRequest(id, currentUser.getId());
        // Khóa đổi STK khi phiếu đã xếp hàng chờ kế toán chuyển khoản (WAITING_REFUND) hoặc đã đóng (hoàn tất/hủy/từ chối).
        if (returnRequest.getStatus() == ReturnRequestStatus.WAITING_REFUND
                || returnRequest.getStatus() == ReturnRequestStatus.REFUNDED
                || returnRequest.getStatus() == ReturnRequestStatus.CANCELLED
                || returnRequest.getStatus() == ReturnRequestStatus.REJECTED) {
            throw new AppException(ReturnRequestErrorCode.RETURN_BANK_UPDATE_NOT_ALLOWED);
        }

        LocalDateTime now = LocalDateTime.now(returnRequestClock);
        ReturnBankCatalog.validateBankAccountNumber(request.getBankName(), request.getAccountNumber());
        returnRequest.setBankName(request.getBankName());
        returnRequest.setAccountNumber(request.getAccountNumber());
        returnRequest.setAccountHolderName(request.getAccountHolderName());
        evaluateAndMarkRefundEligibleIfReady(returnRequest, now);
        // Chỉ ghi nhận hoàn tất phản hồi nếu phiếu không còn kẹt ở bước chờ khách xác nhận phương án (tránh sót job 3/30 ngày).
        if (returnRequest.getStatus() != ReturnRequestStatus.WAITING_CUSTOMER_FEEDBACK) {
            returnRequest.setCustomerRespondedAt(now);
        }

        ReturnRequest savedRequest = returnRequestRepository.save(returnRequest);
        String message = savedRequest.getStatus() == ReturnRequestStatus.WAITING_REFUND
                ? "Khách hàng đã cung cấp tài khoản ngân hàng. Phiếu #"
                + savedRequest.getReturnCode() + " đã đủ điều kiện chờ hoàn tiền."
                : "Khách hàng đã cập nhật thông tin tài khoản ngân hàng cho phiếu #"
                + savedRequest.getReturnCode() + ".";
        publishCustomerActionEvent(savedRequest, "CUSTOMER_BANK_ACCOUNT_UPDATED", message, now);
        return returnRequestMapper.toReturnRequestResponse(savedRequest);
    }

    /**
     * Chức năng: Khách hàng phản hồi đồng ý hoặc từ chối phương án xử lý (duyệt một phần / trừ phí ship).
     *
     * @param id      Mã ID phiếu trả hàng.
     * @param request DTO chứa lựa chọn `agreed`, ghi chú và thông tin ngân hàng bổ sung (nếu có).
     * @return {@link ReturnRequestResponse} thông tin phiếu sau khi ghi nhận phản hồi.
     */
    @Override
    @Transactional
    public ReturnRequestResponse confirmResolutionPlan(Long id, ReturnRequestConfirmPlanRequest request) {
        User currentUser = userService.getCurrentUserEntity();
        ReturnRequest returnRequest = getLockedOwnedReturnRequest(id, currentUser.getId());
        // Chống khách bấm xác nhận đồng ý nhiều lần liên tiếp.
        if (Boolean.TRUE.equals(returnRequest.getCustomerConfirmedPlan())
                && Boolean.TRUE.equals(request.getAgreed())) {
            throw new AppException(ReturnRequestErrorCode.RETURN_PLAN_ALREADY_CONFIRMED);
        }
        if (returnRequest.getStatus() != ReturnRequestStatus.WAITING_CUSTOMER_FEEDBACK) {
            throw new AppException(ReturnRequestErrorCode.RETURN_NOT_WAITING_CUSTOMER_FEEDBACK);
        }

        validateNoNegativeRefund(returnRequest);

        LocalDateTime now = LocalDateTime.now(returnRequestClock);
        if (request.getCustomerNote() != null && !request.getCustomerNote().isBlank()) {
            returnRequest.setCustomerNote(request.getCustomerNote().trim());
        }

        // Nếu khách gửi kèm thông tin ngân hàng mới trong lúc xác nhận phương án thì cập nhật luôn để đủ điều kiện hoàn tiền.
        if (request.getBankName() != null && !request.getBankName().isBlank()) {
            returnRequest.setBankName(request.getBankName());
        }
        if (request.getAccountNumber() != null && !request.getAccountNumber().isBlank()) {
            returnRequest.setAccountNumber(request.getAccountNumber());
        }
        if (request.getAccountHolderName() != null && !request.getAccountHolderName().isBlank()) {
            returnRequest.setAccountHolderName(request.getAccountHolderName());
        }
        ReturnBankCatalog.validateBankAccountNumber(returnRequest.getBankName(), returnRequest.getAccountNumber());

        if (Boolean.TRUE.equals(request.getAgreed())) {
            // Tình huống 18 & 19: Chỉ chuyển sang diện Đổi ý khi khách đồng ý rõ ràng; giữ nguyên createdAt ban đầu.
            if (Boolean.TRUE.equals(returnRequest.getProposedChangeOfMind())) {
                returnRequest.setReason("CHANGE_OF_MIND");
                returnRequest.setProposedChangeOfMind(false);
            }
            returnRequest.setCustomerConfirmedPlan(true);
            evaluateAndMarkRefundEligibleIfReady(returnRequest, now);
            // Chỉ đánh dấu đã phản hồi xong khi đã đủ cả STK lẫn đồng ý phương án để chuyển sang WAITING_REFUND.
            if (returnRequest.getStatus() == ReturnRequestStatus.WAITING_REFUND) {
                returnRequest.setCustomerRespondedAt(now);
            }
        } else {
            returnRequest.setCustomerConfirmedPlan(false);
            returnRequest.setCustomerRespondedAt(now);
        }

        ReturnRequest savedRequest = returnRequestRepository.save(returnRequest);
        String action;
        String message;
        if (Boolean.TRUE.equals(request.getAgreed())) {
            action = "CUSTOMER_PLAN_CONFIRMED";
            message = savedRequest.getStatus() == ReturnRequestStatus.WAITING_REFUND
                    ? "Khách hàng đã đồng ý phương án xử lý. Phiếu #"
                    + savedRequest.getReturnCode() + " đã sẵn sàng hoàn tiền."
                    : "Khách hàng đã đồng ý phương án xử lý phiếu #"
                    + savedRequest.getReturnCode() + " (đang chờ bổ sung STK nếu còn thiếu).";
        } else {
            action = "CUSTOMER_PLAN_REJECTED";
            message = (savedRequest.getCustomerNote() != null && !savedRequest.getCustomerNote().isBlank())
                    ? "Khách hàng không đồng ý phương án xử lý phiếu #"
                    + savedRequest.getReturnCode() + ". Ghi chú khách: " + savedRequest.getCustomerNote()
                    : "Khách hàng không đồng ý phương án xử lý phiếu #"
                    + savedRequest.getReturnCode() + ". Cần CSKH liên hệ trao đổi lại.";
        }
        publishCustomerActionEvent(savedRequest, action, message, now);
        return returnRequestMapper.toReturnRequestResponse(savedRequest);
    }

    /**
     * Chức năng: Lấy phiếu trả hàng thuộc đúng user hiện tại kèm khóa ghi bi quan (PESSIMISTIC_WRITE).
     *
     * @param id     Mã ID phiếu trả hàng.
     * @param userId Mã ID khách hàng hiện tại.
     * @return {@link ReturnRequest} đã được khóa trong CSDL.
     */
    private ReturnRequest getLockedOwnedReturnRequest(Long id, Long userId) {
        ReturnRequest returnRequest = returnRequestRepository.findOwnedReturnRequestForUpdate(id, userId)
                .orElseThrow(() -> new AppException(ReturnRequestErrorCode.RETURN_REQUEST_NOT_FOUND));
        if (returnRequest.getUser() == null || !Objects.equals(returnRequest.getUser().getId(), userId)) {
            throw new AppException(ReturnRequestErrorCode.RETURN_REQUEST_NOT_FOUND);
        }
        return returnRequest;
    }

    /**
     * Chức năng: Kiểm tra bất biến tài chính, tuyệt đối không để tiền hoàn cuối cùng bị âm.
     * Nếu chưa tính sẵn `refundAmount`, tự động tính bằng `itemsRefundAmount - returnShippingFee`.
     *
     * @param returnRequest Phiếu trả hàng cần kiểm tra tài chính.
     */
    private void validateNoNegativeRefund(ReturnRequest returnRequest) {
        BigDecimal itemsAmount = returnRequest.getItemsRefundAmount();
        BigDecimal shippingFee = returnRequest.getReturnShippingFee();
        BigDecimal finalRefund = returnRequest.getRefundAmount();
        if (finalRefund != null && finalRefund.signum() < 0) {
            throw new AppException(ReturnRequestErrorCode.NEGATIVE_REFUND_NOT_ALLOWED);
        }
        // Phí ship trả về không được lớn hơn hoặc bằng tiền hàng được hoàn (nếu bằng/lớn hơn thì khách không nhận lại được đồng nào hoặc bị âm).
        if (itemsAmount != null && shippingFee != null && shippingFee.signum() > 0) {
            if (shippingFee.compareTo(itemsAmount) >= 0) {
                throw new AppException(ReturnRequestErrorCode.NEGATIVE_REFUND_NOT_ALLOWED);
            }
            if (finalRefund == null) {
                returnRequest.setRefundAmount(itemsAmount.subtract(shippingFee));
            }
        }
    }

    /**
     * Chức năng: Đánh giá tổng hợp xem phiếu đã hội đủ điều kiện chuyển sang trạng thái chờ hoàn tiền (`WAITING_REFUND`) hay chưa.
     * Tại sao phải kiểm tra cả 3 điều kiện: Chỉ được chuyển tiền khi kho đã kiểm hàng xong, khách đã cung cấp đủ 3 thông tin STK, và khách đã đồng ý phương án (nếu bị trừ ship hoặc chỉ duyệt 1 phần).
     *
     * @param returnRequest Phiếu trả hàng cần đánh giá điều kiện.
     * @param now           Mốc thời gian hiện tại để ghi nhận `refundEligibleAt`.
     */
    private void evaluateAndMarkRefundEligibleIfReady(ReturnRequest returnRequest, LocalDateTime now) {
        validateNoNegativeRefund(returnRequest);
        boolean hasInspection = returnRequest.getInspectedAt() != null
                && returnRequest.getRefundAmount() != null
                && returnRequest.getRefundAmount().signum() > 0;
        boolean hasBankInfo = returnRequest.getBankName() != null && !returnRequest.getBankName().isBlank()
                && returnRequest.getAccountNumber() != null && !returnRequest.getAccountNumber().isBlank()
                && returnRequest.getAccountHolderName() != null && !returnRequest.getAccountHolderName().isBlank();
        boolean requiresPlanConfirmation = isPartialOrShippingDeducted(returnRequest);
        boolean planConfirmed = !requiresPlanConfirmation || Boolean.TRUE.equals(returnRequest.getCustomerConfirmedPlan());

        if (hasInspection && hasBankInfo && planConfirmed
                && (returnRequest.getStatus() == ReturnRequestStatus.WAITING_CUSTOMER_FEEDBACK
                || returnRequest.getStatus() == ReturnRequestStatus.INSPECTING)) {
            returnRequest.setStatus(ReturnRequestStatus.WAITING_REFUND);
            // Xóa cờ quá hạn của bước trước để bộ đếm SLA 2 ngày làm việc của Bước 5 hoạt động bình thường.
            returnRequest.setIsOverdue(false);
            returnRequest.setOverdueReason(null);
            returnRequest.setEstimatedCompletionAt(null);
            if (returnRequest.getRefundEligibleAt() == null) {
                returnRequest.setRefundEligibleAt(now);
            }
        }
    }

    /**
     * Chức năng: Kiểm tra xem phiếu có thuộc diện hoàn một phần (acceptedQuantity != quantity) hoặc có khấu trừ phí ship hay không.
     *
     * @param returnRequest Phiếu trả hàng cần kiểm tra.
     * @return true nếu cần khách hàng xác nhận đồng ý phương án xử lý trước khi hoàn tiền.
     */
    private boolean isPartialOrShippingDeducted(ReturnRequest returnRequest) {
        if (Boolean.TRUE.equals(returnRequest.getProposedChangeOfMind())) {
            return true;
        }
        if (returnRequest.getReturnShippingFee() != null && returnRequest.getReturnShippingFee().signum() > 0) {
            return true;
        }
        if (returnRequest.getItems() == null) {
            return false;
        }
        for (ReturnRequestItem item : returnRequest.getItems()) {
            if (item.getAcceptedQuantity() != null && item.getQuantity() != null
                    && !Objects.equals(item.getAcceptedQuantity(), item.getQuantity())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Chức năng: Kiểm tra tính hợp lệ của toàn bộ danh sách sản phẩm xin trả (không trùng dòng, đúng thuộc đơn hàng, đủ số lượng còn lại).
     *
     * @param orderId                 Mã ID đơn hàng gốc.
     * @param requestedItems          Danh sách sản phẩm và số lượng khách xin trả.
     * @param excludedReturnRequestId Mã phiếu trả hàng cần loại trừ (dùng khi đang sửa phiếu, truyền null nếu tạo mới).
     * @return Map ánh xạ từ `orderItemId` sang Entity `OrderItem` tương ứng để tái sử dụng, tránh query lại nhiều lần.
     */
    private Map<Long, OrderItem> validateRequestedItems(
            Long orderId, List<ReturnRequestItemRequest> requestedItems, Long excludedReturnRequestId) {
        // Dùng LinkedHashMap để vừa tra cứu trùng lặp O(1), vừa giữ nguyên thứ tự sản phẩm client gửi lên.
        Map<Long, OrderItem> orderItems = new LinkedHashMap<>();
        for (ReturnRequestItemRequest requestedItem : requestedItems) {
            if (orderItems.containsKey(requestedItem.getOrderItemId())) {
                throw new AppException(ReturnRequestErrorCode.DUPLICATE_ITEM);
            }
            OrderItem orderItem = orderItemRepository
                    .findByIdAndOrderId(requestedItem.getOrderItemId(), orderId)
                    .orElseThrow(() -> new AppException(ReturnRequestErrorCode.ITEM_NOT_IN_ORDER));
            checkRemainingQuantity(orderItem, requestedItem.getQuantity(), excludedReturnRequestId);
            orderItems.put(orderItem.getId(), orderItem);
        }
        return orderItems;
    }

    /**
     * Chức năng: Kiểm tra đơn hàng đã giao thành công (`DELIVERED`) và còn nằm trong thời hạn đổi trả 7 ngày hay chưa.
     *
     * @param order Entity đơn hàng gốc cần kiểm tra.
     */
    private void checkDeliveryTime(Order order) {
        if (order.getOrderStatus() != OrderStatus.DELIVERED) {
            throw new AppException(ReturnRequestErrorCode.ORDER_NOT_DELIVERED);
        }
        if (order.getDeliveredAt() == null) {
            throw new AppException(ReturnRequestErrorCode.DELIVERY_TIME_MISSING);
        }
        // Quy đổi theo múi giờ Việt Nam để tính chính xác mốc 7 x 24 giờ kể từ lúc nhận hàng.
        Instant deliveredAt = order.getDeliveredAt().atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant();
        Instant now = returnRequestClock.instant();
        if (deliveredAt.isAfter(now)) {
            throw new AppException(ReturnRequestErrorCode.DELIVERY_TIME_INVALID);
        }
        // Gồm cả đúng thời điểm kết thúc 7 x 24 giờ; không trừ cuối tuần/ngày lễ.
        if (now.isAfter(deliveredAt.plus(Duration.ofDays(7)))) {
            throw new AppException(ReturnRequestErrorCode.RETURN_WINDOW_EXPIRED);
        }
    }

    /**
     * Chức năng: Tính toán số lượng còn lại được phép trả của một dòng sản phẩm, chống gian lận gửi nhiều phiếu vượt quá số lượng đã mua.
     *
     * @param orderItem               Dòng sản phẩm trong đơn hàng gốc.
     * @param requestedQuantity       Số lượng khách đang xin trả lần này.
     * @param excludedReturnRequestId ID phiếu đang sửa (để loại trừ số lượng cũ của chính nó), null nếu là tạo mới.
     */
    private void checkRemainingQuantity(OrderItem orderItem, int requestedQuantity, Long excludedReturnRequestId) {
        long usedQuantity = returnRefundCalculator.calculateUsedQuantity(
                orderItem,
                returnRequestItemRepository.findForReturnValidation(orderItem.getId()),
                excludedReturnRequestId
        );
        if (requestedQuantity > (long) orderItem.getQuantity() - usedQuantity) {
            throw new AppException(ReturnRequestErrorCode.QUANTITY_EXCEEDED);
        }
    }

    /**
     * Tính sẵn số tiền hoàn tạm tính cho từng món và tổng phiếu ngay khi khách tạo hoặc sửa phiếu.
     */
    private void applyProvisionalRefundAmounts(Order order, ReturnRequest returnRequest) {
        if (order == null || returnRequest == null || returnRequest.getItems() == null) {
            return;
        }
        BigDecimal total = BigDecimal.ZERO;
        for (ReturnRequestItem item : returnRequest.getItems()) {
            if (item.getOrderItem() == null || item.getQuantity() == null || item.getQuantity() <= 0) {
                item.setItemRefundAmount(BigDecimal.ZERO);
                continue;
            }
            List<ReturnRequestItem> history =
                    returnRequestItemRepository.findForReturnValidation(item.getOrderItem().getId());
            BigDecimal itemRefund = returnRefundCalculator.calculateItemRefundAmount(
                    order,
                    item.getOrderItem(),
                    item.getQuantity(),
                    returnRequest.getId(),
                    history
            );
            item.setItemRefundAmount(itemRefund);
            total = total.add(itemRefund);
        }
        returnRequest.setItemsRefundAmount(total);
        returnRequest.setRefundAmount(total);
    }

    /**
     * Gán chính sách phí vận chuyển ban đầu ngay lúc tạo/sửa phiếu:
     * - Tự mang đến cửa hàng: phí ship = 0đ, phí GHN = 0đ.
     * - Hàng lỗi / giao sai: phí khách chịu = 0đ.
     * - Đổi ý + gọi shipper GHN: tạm để null để ước tính cước GHN ngoài transaction.
     */
    private void applyInitialShippingFeePolicy(ReturnRequest returnRequest) {
        if (returnRequest == null) {
            return;
        }
        if (isSelfDropOffRequest(returnRequest)) {
            returnRequest.setReturnShippingFee(BigDecimal.ZERO);
            returnRequest.setGhnShippingFee(BigDecimal.ZERO);
            return;
        }
        if (!"CHANGE_OF_MIND".equals(returnRequest.getReason())) {
            returnRequest.setReturnShippingFee(BigDecimal.ZERO);
            returnRequest.setGhnShippingFee(null);
            return;
        }
        returnRequest.setReturnShippingFee(null);
        returnRequest.setGhnShippingFee(null);
    }

    private boolean isSelfDropOffRequest(ReturnRequest returnRequest) {
        return isBlank(returnRequest.getPickupAddress())
                && isBlank(returnRequest.getPickupProvinceName())
                && isBlank(returnRequest.getPickupWardName())
                && isBlank(returnRequest.getPickupContactName())
                && isBlank(returnRequest.getPickupPhone());
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private SavedReturnDraft buildSavedDraft(ReturnRequest savedRequest, Long userId) {
        ReturnRequestResponse response = returnRequestMapper.toReturnRequestResponse(savedRequest);
        boolean shouldPreview = "CHANGE_OF_MIND".equals(savedRequest.getReason())
                && !isSelfDropOffRequest(savedRequest)
                && returnRequestShippingService != null;
        GhnOrderCreationRequest ghnPayload = null;
        if (shouldPreview) {
            try {
                ghnPayload = returnRequestShippingService.buildReturnPickupOrderRequest(savedRequest);
            } catch (Exception ex) {
                log.warn("Không thể dựng payload ước tính cước GHN cho phiếu {}: {}",
                        savedRequest.getReturnCode(), ex.getMessage());
            }
        }
        return new SavedReturnDraft(
                response,
                savedRequest.getId(),
                userId,
                savedRequest.getReturnCode(),
                shouldPreview && ghnPayload != null,
                ghnPayload
        );
    }

    private ReturnRequestResponse resolveAndPersistEstimatedShippingFee(SavedReturnDraft draft) {
        if (draft == null || !draft.shouldPreviewFee() || draft.ghnRequest() == null || returnRequestShippingService == null) {
            return draft == null ? null : draft.response();
        }
        long previewFee;
        try {
            previewFee = returnRequestShippingService.previewReturnPickupFee(draft.ghnRequest(), draft.returnCode());
        } catch (Exception ex) {
            log.warn("Không thể ước tính trước cước GHN cho phiếu {} lúc tạo/sửa ({}). Giữ phí tạm trống để tính khi duyệt.",
                    draft.returnCode(), ex.getMessage());
            return draft.response();
        }
        if (previewFee <= 0) {
            return draft.response();
        }
        BigDecimal fee = BigDecimal.valueOf(previewFee);
        return executeInTransaction(() -> {
            ReturnRequest locked = getLockedOwnedReturnRequest(draft.returnRequestId(), draft.userId());
            if (locked.getStatus() != ReturnRequestStatus.PENDING_APPROVAL
                    || !"CHANGE_OF_MIND".equals(locked.getReason())
                    || isSelfDropOffRequest(locked)) {
                return returnRequestMapper.toReturnRequestResponse(locked);
            }
            locked.setGhnShippingFee(fee);
            locked.setReturnShippingFee(fee);
            BigDecimal itemsTotal = locked.getItemsRefundAmount() == null ? BigDecimal.ZERO : locked.getItemsRefundAmount();
            locked.setRefundAmount(BigDecimal.ZERO.max(itemsTotal.subtract(fee)));
            ReturnRequest updated = returnRequestRepository.save(locked);
            return returnRequestMapper.toReturnRequestResponse(updated);
        });
    }

    private <T> T executeInTransaction(java.util.function.Supplier<T> action) {
        if (transactionTemplate == null) {
            return action.get();
        }
        return transactionTemplate.execute(status -> action.get());
    }

    private record SavedReturnDraft(
            ReturnRequestResponse response,
            Long returnRequestId,
            Long userId,
            String returnCode,
            boolean shouldPreviewFee,
            GhnOrderCreationRequest ghnRequest
    ) {
    }

    /**
     * Đối chiếu danh sách URL ảnh cũ khách muốn giữ lại với ảnh hiện có trên phiếu, chống chèn URL lạ từ client.
     */
    private List<ReturnRequestImage> resolveRetainedImages(
            List<ReturnRequestImage> existingImages,
            List<String> retainedUrls) {
        if (retainedUrls == null || retainedUrls.isEmpty()) {
            return List.of();
        }
        Map<String, ReturnRequestImage> byUrl = new LinkedHashMap<>();
        for (ReturnRequestImage existing : existingImages) {
            if (existing.getImageUrl() != null) {
                byUrl.put(existing.getImageUrl(), existing);
            }
        }
        Map<String, ReturnRequestImage> selected = new LinkedHashMap<>();
        for (String rawUrl : retainedUrls) {
            String url = rawUrl == null ? "" : rawUrl.trim();
            ReturnRequestImage match = byUrl.get(url);
            if (match == null) {
                throw new AppException(ReturnRequestErrorCode.IMAGE_UPLOAD_REQUIRED);
            }
            selected.putIfAbsent(url, match);
        }
        return new ArrayList<>(selected.values());
    }

    /**
     * Chức năng: Gán snapshot địa chỉ và thông tin người liên hệ lấy hàng trả khi tạo phiếu mới.
     * Nếu khách chọn {@code pickupAddressId} thì tra cứu trong sổ địa chỉ của chính khách hàng đó (chống IDOR)
     * và chép bản sao cứng; nếu không truyền thì tự động lấy mặc định từ đơn hàng gốc {@code Order}.
     *
     * @param returnRequest Phiếu trả hàng mới đang khởi tạo.
     * @param order         Đơn hàng gốc đã được xác minh quyền sở hữu.
     * @param currentUser   Khách hàng đang đăng nhập.
     * @param request       DTO tạo phiếu trả hàng chứa {@code pickupAddressId}, {@code pickupContactName}, {@code pickupPhone} (tùy chọn).
     */
    private void applyPickupAddressForCreate(
            ReturnRequest returnRequest,
            Order order,
            User currentUser,
            ReturnRequestCreationRequest request
    ) {
        if (Boolean.TRUE.equals(request.getSelfDropOff())) {
            clearPickupAddress(returnRequest);
            return;
        }
        if (request.getPickupAddressId() != null) {
            UserAddress selectedAddress = resolveOwnedCompletePickupAddress(
                    request.getPickupAddressId(), currentUser.getId());
            returnRequest.setPickupAddress(trimToNull(selectedAddress.getFullAddress()));
            returnRequest.setPickupProvinceName(trimToNull(selectedAddress.getProvinceName()));
            returnRequest.setPickupWardName(trimToNull(selectedAddress.getWardName()));
        } else {
            // Không gửi pickupAddressId -> mặc định chép snapshot địa chỉ giao hàng từ đơn hàng gốc.
            returnRequest.setPickupAddress(trimToNull(order.getShippingAddress()));
            returnRequest.setPickupProvinceName(trimToNull(order.getShippingProvinceName()));
            returnRequest.setPickupWardName(trimToNull(order.getShippingWardName()));
        }

        // Tên & SĐT người bàn giao: ưu tiên giá trị khách truyền mới, nếu bỏ trống thì fallback từ đơn hàng gốc.
        String contactName = trimToNull(request.getPickupContactName());
        returnRequest.setPickupContactName(contactName != null ? contactName : trimToNull(order.getShippingRecipientName()));

        String contactPhone = trimToNull(request.getPickupPhone());
        returnRequest.setPickupPhone(contactPhone != null ? contactPhone : trimToNull(order.getShippingPhone()));
    }

    /**
     * Chức năng: Cập nhật snapshot địa chỉ và thông tin người liên hệ lấy hàng khi khách sửa phiếu ở trạng thái chờ duyệt.
     * Chỉ ghi đè các thông tin khách có truyền lên; giữ nguyên dữ liệu hiện có nếu khách để trống.
     * Nếu {@code selfDropOff = true} thì xóa trắng 5 trường lấy hàng; nếu {@code selfDropOff = false} mà thiếu
     * dữ liệu hiện có thì tự khôi phục từ sổ địa chỉ hoặc đơn hàng gốc.
     *
     * @param returnRequest Phiếu trả hàng đang chỉnh sửa.
     * @param currentUser   Khách hàng đang đăng nhập.
     * @param request       DTO cập nhật phiếu trả hàng.
     */
    private void applyPickupAddressForUpdate(
            ReturnRequest returnRequest,
            User currentUser,
            ReturnRequestUpdateRequest request
    ) {
        if (Boolean.TRUE.equals(request.getSelfDropOff())) {
            clearPickupAddress(returnRequest);
            return;
        }
        Order order = returnRequest.getOrder();
        if (request.getPickupAddressId() != null) {
            UserAddress selectedAddress = resolveOwnedCompletePickupAddress(
                    request.getPickupAddressId(), currentUser.getId());
            returnRequest.setPickupAddress(trimToNull(selectedAddress.getFullAddress()));
            returnRequest.setPickupProvinceName(trimToNull(selectedAddress.getProvinceName()));
            returnRequest.setPickupWardName(trimToNull(selectedAddress.getWardName()));
        } else if (Boolean.FALSE.equals(request.getSelfDropOff())
                && trimToNull(returnRequest.getPickupAddress()) == null
                && order != null) {
            returnRequest.setPickupAddress(trimToNull(order.getShippingAddress()));
            returnRequest.setPickupProvinceName(trimToNull(order.getShippingProvinceName()));
            returnRequest.setPickupWardName(trimToNull(order.getShippingWardName()));
        }
        String contactName = trimToNull(request.getPickupContactName());
        if (contactName != null) {
            returnRequest.setPickupContactName(contactName);
        } else if (Boolean.FALSE.equals(request.getSelfDropOff())
                && trimToNull(returnRequest.getPickupContactName()) == null
                && order != null) {
            returnRequest.setPickupContactName(trimToNull(order.getShippingRecipientName()));
        }
        String contactPhone = trimToNull(request.getPickupPhone());
        if (contactPhone != null) {
            returnRequest.setPickupPhone(contactPhone);
        } else if (Boolean.FALSE.equals(request.getSelfDropOff())
                && trimToNull(returnRequest.getPickupPhone()) == null
                && order != null) {
            returnRequest.setPickupPhone(trimToNull(order.getShippingPhone()));
        }
    }

    /**
     * Xóa trắng toàn bộ thông tin địa chỉ và người liên hệ lấy hàng khi khách chọn tự mang hàng đến cửa hàng.
     *
     * @param returnRequest Phiếu trả hàng cần xóa thông tin lấy hàng.
     */
    private void clearPickupAddress(ReturnRequest returnRequest) {
        returnRequest.setPickupAddress(null);
        returnRequest.setPickupProvinceName(null);
        returnRequest.setPickupWardName(null);
        returnRequest.setPickupContactName(null);
        returnRequest.setPickupPhone(null);
    }

    /**
     * Chức năng: Tra cứu địa chỉ trong sổ địa chỉ {@code user_addresses} thuộc quyền sở hữu của khách hàng
     * và xác minh địa chỉ đã có đầy đủ số nhà/đường, Tỉnh/Thành phố và Phường/Xã phục vụ gọi GHN.
     *
     * @param pickupAddressId ID bản ghi trong bảng {@code user_addresses}.
     * @param userId          ID khách hàng đang đăng nhập (dùng chống IDOR).
     * @return Thực thể {@link UserAddress} hợp lệ và đầy đủ thông tin hành chính.
     */
    private UserAddress resolveOwnedCompletePickupAddress(Long pickupAddressId, Long userId) {
        // Truy vấn kèm userId để chống IDOR: địa chỉ không tồn tại hoặc thuộc tài khoản khác đều trả cùng 1 mã lỗi.
        UserAddress address = userAddressRepository.findByIdAndUserId(pickupAddressId, userId)
                .orElseThrow(() -> new AppException(ReturnRequestErrorCode.PICKUP_ADDRESS_NOT_FOUND));
        if (trimToNull(address.getFullAddress()) == null
                || trimToNull(address.getProvinceName()) == null
                || trimToNull(address.getWardName()) == null) {
            throw new AppException(ReturnRequestErrorCode.PICKUP_ADDRESS_INCOMPLETE);
        }
        return address;
    }

    /**
     * Chức năng: Cắt khoảng trắng hai đầu của chuỗi và quy về {@code null} nếu chuỗi rỗng hoặc chỉ chứa khoảng trắng.
     *
     * @param value Chuỗi đầu vào cần chuẩn hóa.
     * @return Chuỗi đã cắt khoảng trắng, hoặc {@code null} nếu đầu vào rỗng.
     */
    private String trimToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    /**
     * Chức năng: Phát sự kiện thay đổi phiếu từ thao tác của khách hàng để module thông báo báo cho nhân viên/kế toán sau khi DB commit.
     *
     * @param returnRequest Phiếu trả hàng đã lưu thay đổi.
     * @param action        Mã hành động nghiệp vụ vừa thực hiện.
     * @param message       Thông điệp chi tiết cho nhân viên/kế toán.
     * @param now           Thời điểm phát sinh thao tác.
     */
    private void publishCustomerActionEvent(ReturnRequest returnRequest, String action, String message, LocalDateTime now) {
        if (eventPublisher == null) {
            return;
        }
        Long recipientId = returnRequest.getUser() != null ? returnRequest.getUser().getId() : null;
        eventPublisher.publishEvent(new ReturnRequestStatusChangedEvent(
                recipientId,
                returnRequest.getId(),
                returnRequest.getReturnCode(),
                returnRequest.getStatus(),
                action,
                message,
                now
        ));
    }

    /**
     * Chức năng: Sinh mã phiếu trả hàng duy nhất dài 30 ký tự (bắt đầu bằng "RT") và kiểm tra không trùng lặp trong CSDL.
     *
     * @return Chuỗi mã phiếu trả hàng duy nhất.
     */
    private String generateReturnCode() {
        String returnCode;
        do {
            returnCode = "RT" + UUID.randomUUID().toString().replace("-", "").substring(0, 28);
        } while (returnRequestRepository.existsByReturnCode(returnCode));
        return returnCode;
    }
}
