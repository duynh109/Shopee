import { Category } from './category.type'

// Một phân loại hàng (API_SPEC §2.3). name "" = phân loại mặc định của sản phẩm không có phân loại
export interface Variant {
  id: string
  name: string
  price: number
  priceBeforeDiscount: number | null
  quantity: number
  image: string | null
}

// Dạng rút gọn — GET /api/products và product lồng trong dòng giỏ hàng.
// price là giá thấp nhất trong các phân loại; không có tồn kho (tồn kho nằm ở từng phân loại)
export interface ProductSummary {
  id: string
  name: string
  image: string
  price: number
  priceBeforeDiscount: number | null
  sold: number
  view: number
  rating: number
  category: Category
  createdAt: string
  updatedAt: string
}

// Dạng đầy đủ — GET /api/products/{id}: thêm album ảnh, mô tả HTML và các phân loại (luôn có ít nhất một)
export interface Product extends ProductSummary {
  images: string[]
  description: string
  variants: Variant[]
}

export interface ProductListConfig {
  page?: number | string
  limit?: number | string
  sortBy?: 'createdAt' | 'view' | 'sold' | 'price'
  order?: 'asc' | 'desc'
  exclude?: string
  ratingFilter?: number | string
  priceMax?: number | string
  priceMin?: number | string
  name?: string
  category?: string
}
