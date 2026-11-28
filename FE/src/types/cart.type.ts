import { ProductSummary, Variant } from './product.type'

// Không có field giá ở cấp dòng: giá và tồn kho đọc từ variant. product.price là giá thấp nhất của cả sản phẩm,
// tính tiền theo nó là sai tiền (API_SPEC §2.4)
export interface CartItem {
  id: string
  quantity: number
  product: ProductSummary
  variant: Variant
  createdAt: string
  updatedAt: string
}
