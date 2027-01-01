#include <jni.h>
#include <dlfcn.h>
#include <android/log.h>
#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <cstdlib>
#include <vector>
#include <string>
#include <mutex>
#include <regex>

#define LOG_TAG "PdfiumAnnotation"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__)
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
// Shared with Kotlin PdfiumAnnotationExporter.EXPORT_GEOM_TAG — filter: adb logcat -s PdfExportGeom
#define LOGG(...) __android_log_print(ANDROID_LOG_DEBUG, "PdfExportGeom", __VA_ARGS__)

struct FS_RECTF_BRIDGE {
    float left;
    float top;
    float right;
    float bottom;
};

struct FS_POINTF_BRIDGE {
    float x;
    float y;
};

struct FS_QUADPOINTSF_BRIDGE {
    float x1;
    float y1;
    float x2;
    float y2;
    float x3;
    float y3;
    float x4;
    float y4;
};

struct FPDF_FILEWRITE_BRIDGE {
    int version;
    int (*WriteBlock)(FPDF_FILEWRITE_BRIDGE* self, const void* data, unsigned long size);
};

typedef double (*FPDFText_GetFontSize_t)(void* text_page, int index);
typedef int (*FPDFText_GetFontWeight_t)(void* text_page, int index);
typedef int (*FPDFText_GetFontInfo_t)(void* text_page, int index, void* buffer, unsigned long buflen, int* flags);
typedef int (*FPDFText_GetCharBox_t)(void* text_page, int index, double* left, double* right, double* bottom, double* top);
typedef int (*FPDFPage_GetAnnotCount_t)(void* page);
typedef void* (*FPDFPage_GetAnnot_t)(void* page, int index);
typedef int (*FPDFAnnot_GetSubtype_t)(void* annot);
typedef int (*FPDFAnnot_GetRect_t)(void* annot, void* rect);
typedef unsigned long (*FPDFAnnot_GetStringValue_t)(void* annot, const char* key, void* buffer, unsigned long buflen);
typedef int (*FPDFAnnot_GetColor_t)(void* annot, int type, unsigned int* R, unsigned int* G, unsigned int* B, unsigned int* A);
typedef int (*FPDFPage_CountObjects_t)(void* page);
typedef void* (*FPDFPage_GetObject_t)(void* page, int index);
typedef int (*FPDFPageObj_GetType_t)(void* page_object);
typedef void* (*FPDFImageObj_GetBitmap_t)(void* image_object);
typedef void* (*FPDFBitmap_CreateEx_t)(int width, int height, int format, void* first_scan, int stride);
typedef int (*FPDFBitmap_GetWidth_t)(void* bitmap);
typedef int (*FPDFBitmap_GetHeight_t)(void* bitmap);
typedef int (*FPDFBitmap_GetStride_t)(void* bitmap);
typedef void* (*FPDFBitmap_GetBuffer_t)(void* bitmap);
typedef void (*FPDFBitmap_Destroy_t)(void* bitmap);
typedef int (*FPDFPageObj_GetBounds_t)(void* page_object, float* left, float* bottom, float* right, float* top);
typedef int (*FPDF_DoAnnotAction_t)(void* annot, int action_type);
typedef void* (*FPDFAnnot_GetWidgetAtPoint_t)(void* page, double page_x, double page_y);
typedef void* (*FPDFLink_GetAction_t)(void* link);
typedef unsigned long (*FPDFAction_GetType_t)(void* action);
typedef void* (*FPDFLink_GetAnnot_t)(void* link);
typedef int (*FPDFAnnot_GetFlags_t)(void* annot);
typedef int (*FPDFAnnot_SetFlags_t)(void* annot, int flags);
typedef unsigned long (*FPDFAnnot_GetFormFieldName_t)(void* hFPDFTextPage, void* annot, void* buffer, unsigned long buflen);
typedef void* (*FPDFLink_GetLinkAtPoint_t)(void* page, double x, double y);
typedef unsigned long (*FPDFAction_GetURIPath_t)(void* document, void* action, void* buffer, unsigned long buflen);
typedef void* (*FPDFLink_GetDest_t)(void* document, void* link);
typedef void* (*FPDFAction_GetDest_t)(void* document, void* action);
typedef int (*FPDFDest_GetDestPageIndex_t)(void* document, void* dest);
typedef unsigned long (*FPDFAction_GetFilePath_t)(void* action, void* buffer, unsigned long buflen);
typedef void* (*FPDF_LoadDocument_t)(const char* file_path, const char* password);
typedef void (*FPDF_CloseDocument_t)(void* document);
typedef int (*FPDF_GetPageCount_t)(void* document);
typedef void* (*FPDF_LoadPage_t)(void* document, int page_index);
typedef void (*FPDF_ClosePage_t)(void* page);
typedef float (*FPDF_GetPageWidthF_t)(void* page);
typedef float (*FPDF_GetPageHeightF_t)(void* page);
typedef double (*FPDF_GetPageWidth_t)(void* page);
typedef double (*FPDF_GetPageHeight_t)(void* page);
typedef void* (*FPDFPage_CreateAnnot_t)(void* page, int subtype);
typedef int (*FPDFAnnot_SetRect_t)(void* annot, const FS_RECTF_BRIDGE* rect);
typedef int (*FPDFAnnot_SetColor_t)(void* annot, int type, unsigned int R, unsigned int G, unsigned int B, unsigned int A);
typedef int (*FPDFAnnot_SetBorder_t)(void* annot, float horizontal_radius, float vertical_radius, float border_width);
typedef int (*FPDFAnnot_SetStringValue_t)(void* annot, const char* key, const unsigned short* value);
typedef int (*FPDFAnnot_AddInkStroke_t)(void* annot, const FS_POINTF_BRIDGE* points, size_t point_count);
typedef int (*FPDFAnnot_SetAP_t)(void* annot, int appearance_mode, const unsigned short* value);
typedef int (*FPDFAnnot_AppendAttachmentPoints_t)(void* annot, const FS_QUADPOINTSF_BRIDGE* quad_points);
typedef void (*FPDFPage_InsertObject_t)(void* page, void* page_object);
typedef void* (*FPDFPageObj_NewImageObj_t)(void* document);
typedef int (*FPDFImageObj_SetMatrix_t)(void* image_object, double a, double b, double c, double d, double e, double f);
typedef int (*FPDFImageObj_GetMatrix_t)(void* image_object, double* a, double* b, double* c, double* d, double* e, double* f);
typedef int (*FPDFImageObj_SetBitmap_t)(void** pages, int nCount, void* image_object, void* bitmap);
typedef int (*FPDFPage_GetMediaBox_t)(void* page, float* left, float* bottom, float* right, float* top);
typedef int (*FPDF_GetPageBoundingBox_t)(void* page, FS_RECTF_BRIDGE* box);
typedef int (*FPDFPage_GetCropBox_t)(void* page, float* left, float* bottom, float* right, float* top);

struct FsMatrixBridge {
    float a, b, c, d, e, f;
};
typedef int (*FPDFPageObj_GetMatrix_t)(void* page_object, FsMatrixBridge* matrix);
typedef void (*FPDFPageObj_Transform_t)(void* page_object, double a, double b, double c, double d, double e, double f);
typedef void (*FPDFPageObj_Destroy_t)(void* page_object);
typedef int (*FPDFPage_GenerateContent_t)(void* page);
typedef int (*FPDF_SaveAsCopy_t)(void* document, FPDF_FILEWRITE_BRIDGE* file_write, unsigned long flags);
typedef int (*FPDFPage_GetRotation_t)(void* page);

static FPDFLink_GetLinkAtPoint_t get_link_at_point_func = nullptr;
static FPDFAction_GetURIPath_t get_uri_path_func = nullptr;
static FPDFLink_GetDest_t get_dest_func = nullptr;
static FPDFAction_GetDest_t get_action_dest_func = nullptr;
static FPDFDest_GetDestPageIndex_t get_dest_page_index_func = nullptr;
static FPDFAction_GetFilePath_t get_file_path_func = nullptr;
static std::recursive_mutex g_pdfium_mutex;
static FPDFLink_GetAnnot_t get_link_annot_func = nullptr;
static FPDFLink_GetAction_t get_link_action_func = nullptr;
static FPDFAction_GetType_t get_action_type_func = nullptr;
static FPDF_DoAnnotAction_t do_annot_action_func = nullptr;
static FPDFAnnot_GetWidgetAtPoint_t get_widget_at_point_func = nullptr;
static FPDFPage_CountObjects_t count_objects_func = nullptr;
static FPDFPage_GetObject_t get_object_func = nullptr;
static FPDFPageObj_GetType_t get_object_type_func = nullptr;
static FPDFImageObj_GetBitmap_t get_image_bitmap_func = nullptr;
static FPDFBitmap_CreateEx_t bitmap_create_ex_func = nullptr;
static FPDFBitmap_GetWidth_t bitmap_get_width_func = nullptr;
static FPDFBitmap_GetHeight_t bitmap_get_height_func = nullptr;
static FPDFBitmap_GetStride_t bitmap_get_stride_func = nullptr;
static FPDFBitmap_GetBuffer_t bitmap_get_buffer_func = nullptr;
static FPDFBitmap_Destroy_t bitmap_destroy_func = nullptr;
static FPDFPageObj_GetBounds_t get_object_bounds_func = nullptr;
static FPDFPage_GetAnnotCount_t get_annot_count_func = nullptr;
static FPDFPage_GetAnnot_t get_annot_func = nullptr;
static FPDFAnnot_GetSubtype_t get_annot_subtype_func = nullptr;
static FPDFAnnot_GetRect_t get_annot_rect_func = nullptr;
static FPDFAnnot_GetStringValue_t get_annot_string_func = nullptr;
static FPDFAnnot_GetColor_t get_annot_color_func = nullptr;
static void* pdfium_handle = nullptr;
static FPDFText_GetFontSize_t get_font_size_func = nullptr;
static FPDFText_GetFontWeight_t get_font_weight_func = nullptr;
static FPDFText_GetFontInfo_t get_font_info_func = nullptr;
static FPDFText_GetCharBox_t get_char_box_func = nullptr;
static FPDFAnnot_GetFlags_t get_annot_flags_func = nullptr;
static FPDFAnnot_SetFlags_t set_annot_flags_func = nullptr;
static FPDFAnnot_GetFormFieldName_t get_form_field_name_func = nullptr;

typedef void* (*FPDFAnnot_GetLinkedAnnot_t)(void* annot, const char* key);
typedef int (*FPDFAnnot_SetLinkedAnnot_t)(void* annot, const char* key, void* linked_annot);
typedef void (*FPDFPage_CloseAnnot_t)(void* annot);

static FPDFAnnot_GetLinkedAnnot_t get_linked_annot_func = nullptr;
static FPDFAnnot_SetLinkedAnnot_t set_linked_annot_func = nullptr;
static FPDFPage_CloseAnnot_t close_annot_func = nullptr;
static FPDF_LoadDocument_t load_document_func = nullptr;
static FPDF_CloseDocument_t close_document_func = nullptr;
static FPDF_GetPageCount_t get_page_count_func = nullptr;
static FPDF_LoadPage_t load_page_func = nullptr;
static FPDF_ClosePage_t close_page_func = nullptr;
static FPDF_GetPageWidthF_t get_page_width_func = nullptr;
static FPDF_GetPageHeightF_t get_page_height_func = nullptr;
static FPDF_GetPageWidth_t get_page_width_double_func = nullptr;
static FPDF_GetPageHeight_t get_page_height_double_func = nullptr;
static FPDFPage_CreateAnnot_t create_annot_func = nullptr;
static FPDFAnnot_SetRect_t set_annot_rect_func = nullptr;
static FPDFAnnot_SetColor_t set_annot_color_func = nullptr;
static FPDFAnnot_SetBorder_t set_annot_border_func = nullptr;
static FPDFAnnot_SetStringValue_t set_annot_string_value_func = nullptr;
static FPDFAnnot_AddInkStroke_t add_ink_stroke_func = nullptr;
static FPDFAnnot_SetAP_t set_annot_ap_func = nullptr;
static FPDFAnnot_AppendAttachmentPoints_t append_attachment_points_func = nullptr;
static FPDFPage_InsertObject_t insert_page_object_func = nullptr;
static FPDFPageObj_NewImageObj_t new_image_object_func = nullptr;
static FPDFImageObj_SetMatrix_t set_image_matrix_func = nullptr;
static FPDFImageObj_GetMatrix_t get_image_matrix_func = nullptr;
static FPDFPageObj_GetMatrix_t get_page_obj_matrix_func = nullptr;
static FPDFImageObj_SetBitmap_t set_image_bitmap_func = nullptr;
static FPDFPage_GetMediaBox_t get_page_mediabox_func = nullptr;
static FPDF_GetPageBoundingBox_t get_page_bounds_func = nullptr;
static FPDFPage_GetCropBox_t get_page_cropbox_func = nullptr;
static FPDFPageObj_Transform_t transform_page_object_func = nullptr;
static FPDFPageObj_Destroy_t destroy_page_object_func = nullptr;
static FPDFPage_GenerateContent_t generate_content_func = nullptr;
static FPDF_SaveAsCopy_t save_as_copy_func = nullptr;
static FPDFPage_GetRotation_t get_page_rotation_func = nullptr;

static bool init_pdfium() {
    if (pdfium_handle) return true;

    pdfium_handle = dlopen("libpdfium.so", RTLD_LAZY);
    if (!pdfium_handle) {
        LOGE("Failed to hook into libpdfium.so: %s", dlerror());
        return false;
    }

    // --- Text Functions ---
    get_font_size_func   = (FPDFText_GetFontSize_t)   dlsym(pdfium_handle, "FPDFText_GetFontSize");
    get_font_weight_func = (FPDFText_GetFontWeight_t) dlsym(pdfium_handle, "FPDFText_GetFontWeight");
    get_font_info_func   = (FPDFText_GetFontInfo_t)   dlsym(pdfium_handle, "FPDFText_GetFontInfo");
    get_char_box_func    = (FPDFText_GetCharBox_t)    dlsym(pdfium_handle, "FPDFText_GetCharBox");

    // --- Annotation Functions ---
    get_annot_count_func   = (FPDFPage_GetAnnotCount_t)   dlsym(pdfium_handle, "FPDFPage_GetAnnotCount");
    get_annot_func         = (FPDFPage_GetAnnot_t)        dlsym(pdfium_handle, "FPDFPage_GetAnnot");
    get_annot_subtype_func = (FPDFAnnot_GetSubtype_t)     dlsym(pdfium_handle, "FPDFAnnot_GetSubtype");
    get_annot_rect_func    = (FPDFAnnot_GetRect_t)        dlsym(pdfium_handle, "FPDFAnnot_GetRect");
    get_annot_string_func  = (FPDFAnnot_GetStringValue_t) dlsym(pdfium_handle, "FPDFAnnot_GetStringValue");
    get_annot_color_func   = (FPDFAnnot_GetColor_t)       dlsym(pdfium_handle, "FPDFAnnot_GetColor");
    get_linked_annot_func  = (FPDFAnnot_GetLinkedAnnot_t) dlsym(pdfium_handle, "FPDFAnnot_GetLinkedAnnot");
    set_linked_annot_func  = (FPDFAnnot_SetLinkedAnnot_t) dlsym(pdfium_handle, "FPDFAnnot_SetLinkedAnnot");
    close_annot_func       = (FPDFPage_CloseAnnot_t)      dlsym(pdfium_handle, "FPDFPage_CloseAnnot");
    get_annot_flags_func   = (FPDFAnnot_GetFlags_t)       dlsym(pdfium_handle, "FPDFAnnot_GetFlags");
    set_annot_flags_func   = (FPDFAnnot_SetFlags_t)       dlsym(pdfium_handle, "FPDFAnnot_SetFlags");
    load_document_func     = (FPDF_LoadDocument_t)        dlsym(pdfium_handle, "FPDF_LoadDocument");
    close_document_func    = (FPDF_CloseDocument_t)       dlsym(pdfium_handle, "FPDF_CloseDocument");
    get_page_count_func    = (FPDF_GetPageCount_t)        dlsym(pdfium_handle, "FPDF_GetPageCount");
    load_page_func         = (FPDF_LoadPage_t)            dlsym(pdfium_handle, "FPDF_LoadPage");
    close_page_func        = (FPDF_ClosePage_t)           dlsym(pdfium_handle, "FPDF_ClosePage");
    get_page_width_func    = (FPDF_GetPageWidthF_t)       dlsym(pdfium_handle, "FPDF_GetPageWidthF");
    get_page_height_func   = (FPDF_GetPageHeightF_t)      dlsym(pdfium_handle, "FPDF_GetPageHeightF");
    get_page_width_double_func = (FPDF_GetPageWidth_t)    dlsym(pdfium_handle, "FPDF_GetPageWidth");
    get_page_height_double_func = (FPDF_GetPageHeight_t)  dlsym(pdfium_handle, "FPDF_GetPageHeight");
    get_page_rotation_func = (FPDFPage_GetRotation_t) dlsym(pdfium_handle, "FPDFPage_GetRotation");
    create_annot_func      = (FPDFPage_CreateAnnot_t)     dlsym(pdfium_handle, "FPDFPage_CreateAnnot");
    set_annot_rect_func    = (FPDFAnnot_SetRect_t)        dlsym(pdfium_handle, "FPDFAnnot_SetRect");
    set_annot_color_func   = (FPDFAnnot_SetColor_t)       dlsym(pdfium_handle, "FPDFAnnot_SetColor");
    set_annot_border_func  = (FPDFAnnot_SetBorder_t)      dlsym(pdfium_handle, "FPDFAnnot_SetBorder");
    set_annot_string_value_func = (FPDFAnnot_SetStringValue_t) dlsym(pdfium_handle, "FPDFAnnot_SetStringValue");
    add_ink_stroke_func    = (FPDFAnnot_AddInkStroke_t)   dlsym(pdfium_handle, "FPDFAnnot_AddInkStroke");
    set_annot_ap_func      = (FPDFAnnot_SetAP_t)          dlsym(pdfium_handle, "FPDFAnnot_SetAP");
    append_attachment_points_func = (FPDFAnnot_AppendAttachmentPoints_t) dlsym(pdfium_handle, "FPDFAnnot_AppendAttachmentPoints");
    insert_page_object_func = (FPDFPage_InsertObject_t)   dlsym(pdfium_handle, "FPDFPage_InsertObject");
    new_image_object_func = (FPDFPageObj_NewImageObj_t)   dlsym(pdfium_handle, "FPDFPageObj_NewImageObj");
    set_image_matrix_func = (FPDFImageObj_SetMatrix_t)    dlsym(pdfium_handle, "FPDFImageObj_SetMatrix");
    get_image_matrix_func = (FPDFImageObj_GetMatrix_t)    dlsym(pdfium_handle, "FPDFImageObj_GetMatrix");
    get_page_obj_matrix_func = (FPDFPageObj_GetMatrix_t) dlsym(pdfium_handle, "FPDFPageObj_GetMatrix");
    set_image_bitmap_func = (FPDFImageObj_SetBitmap_t)    dlsym(pdfium_handle, "FPDFImageObj_SetBitmap");
    get_page_mediabox_func = (FPDFPage_GetMediaBox_t) dlsym(pdfium_handle, "FPDFPage_GetMediaBox");
    get_page_bounds_func = (FPDF_GetPageBoundingBox_t) dlsym(pdfium_handle, "FPDF_GetPageBoundingBox");
    get_page_cropbox_func = (FPDFPage_GetCropBox_t) dlsym(pdfium_handle, "FPDFPage_GetCropBox");
    LOGG(
        "pdfium.symbols SetMatrix=%p GetMatrix=%p PageObjGetMatrix=%p GetMediaBox=%p GetCropBox=%p GetRotation=%p",
        (void*) set_image_matrix_func,
        (void*) get_image_matrix_func,
        (void*) get_page_obj_matrix_func,
        (void*) get_page_mediabox_func,
        (void*) get_page_cropbox_func,
        (void*) get_page_rotation_func);
    transform_page_object_func = (FPDFPageObj_Transform_t) dlsym(pdfium_handle, "FPDFPageObj_Transform");
    destroy_page_object_func = (FPDFPageObj_Destroy_t)    dlsym(pdfium_handle, "FPDFPageObj_Destroy");
    generate_content_func  = (FPDFPage_GenerateContent_t) dlsym(pdfium_handle, "FPDFPage_GenerateContent");
    save_as_copy_func      = (FPDF_SaveAsCopy_t)          dlsym(pdfium_handle, "FPDF_SaveAsCopy");

    // --- Object & Bitmap Functions ---
    count_objects_func     = (FPDFPage_CountObjects_t)  dlsym(pdfium_handle, "FPDFPage_CountObjects");
    get_object_func        = (FPDFPage_GetObject_t)     dlsym(pdfium_handle, "FPDFPage_GetObject");
    get_object_type_func   = (FPDFPageObj_GetType_t)    dlsym(pdfium_handle, "FPDFPageObj_GetType");
    get_object_bounds_func = (FPDFPageObj_GetBounds_t)  dlsym(pdfium_handle, "FPDFPageObj_GetBounds");
    get_image_bitmap_func  = (FPDFImageObj_GetBitmap_t) dlsym(pdfium_handle, "FPDFImageObj_GetBitmap");
    bitmap_create_ex_func  = (FPDFBitmap_CreateEx_t)    dlsym(pdfium_handle, "FPDFBitmap_CreateEx");
    bitmap_get_width_func  = (FPDFBitmap_GetWidth_t)    dlsym(pdfium_handle, "FPDFBitmap_GetWidth");
    bitmap_get_height_func = (FPDFBitmap_GetHeight_t)   dlsym(pdfium_handle, "FPDFBitmap_GetHeight");
    bitmap_get_stride_func = (FPDFBitmap_GetStride_t)   dlsym(pdfium_handle, "FPDFBitmap_GetStride");
    bitmap_get_buffer_func = (FPDFBitmap_GetBuffer_t)   dlsym(pdfium_handle, "FPDFBitmap_GetBuffer");
    bitmap_destroy_func    = (FPDFBitmap_Destroy_t)     dlsym(pdfium_handle, "FPDFBitmap_Destroy");

    // --- Interaction, Links & Form Functions ---
    do_annot_action_func     = (FPDF_DoAnnotAction_t)       dlsym(pdfium_handle, "FPDF_DoAnnotAction");
    get_widget_at_point_func = (FPDFAnnot_GetWidgetAtPoint_t) dlsym(pdfium_handle, "FPDFAnnot_GetWidgetAtPoint");
    get_link_action_func     = (FPDFLink_GetAction_t)       dlsym(pdfium_handle, "FPDFLink_GetAction");
    get_action_type_func     = (FPDFAction_GetType_t)       dlsym(pdfium_handle, "FPDFAction_GetType");
    get_link_annot_func      = (FPDFLink_GetAnnot_t)        dlsym(pdfium_handle, "FPDFLink_GetAnnot");
    get_form_field_name_func = (FPDFAnnot_GetFormFieldName_t) dlsym(pdfium_handle, "FPDFAnnot_GetFormFieldName");

    get_link_at_point_func = (FPDFLink_GetLinkAtPoint_t) dlsym(pdfium_handle, "FPDFLink_GetLinkAtPoint");
    get_uri_path_func = (FPDFAction_GetURIPath_t) dlsym(pdfium_handle, "FPDFAction_GetURIPath");
    get_dest_func = (FPDFLink_GetDest_t) dlsym(pdfium_handle, "FPDFLink_GetDest");
    get_action_dest_func = (FPDFAction_GetDest_t) dlsym(pdfium_handle, "FPDFAction_GetDest");
    get_dest_page_index_func = (FPDFDest_GetDestPageIndex_t) dlsym(pdfium_handle, "FPDFDest_GetDestPageIndex");
    get_file_path_func = (FPDFAction_GetFilePath_t) dlsym(pdfium_handle, "FPDFAction_GetFilePath");

    // --- Validation & Logging ---
    bool success = get_annot_count_func && get_annot_func && get_annot_subtype_func &&
                   get_annot_rect_func && get_annot_string_func;

    if (!success) {
        LOGE("Failed to find one or more core annotation functions in libpdfium.so");
    } else {
        LOGI("Pdfium Annotation Bridge initialized successfully.");
    }

    LOGD("PdfInteraction: Flags -> Get:%p Set:%p, FormField -> %p",
         get_annot_flags_func, set_annot_flags_func, get_form_field_name_func);

    if (!get_link_action_func || !do_annot_action_func || !get_widget_at_point_func) {
        LOGE("PdfInteraction: Missing one or more action/widget functions. LinkAction=%p, DoAction=%p, GetWidget=%p",
             get_link_action_func, do_annot_action_func, get_widget_at_point_func);
    } else {
        LOGI("PdfInteraction: Initialization complete. Summary: LinkAction=%p, DoAction=%p, GetWidget=%p",
             get_link_action_func, do_annot_action_func, get_widget_at_point_func);
    }

    if (!load_document_func || !load_page_func || !create_annot_func || !save_as_copy_func) {
        LOGE("PdfiumExport: Missing export functions. LoadDoc=%p LoadPage=%p CreateAnnot=%p Save=%p",
             load_document_func, load_page_func, create_annot_func, save_as_copy_func);
    }

    if (!insert_page_object_func || !new_image_object_func || !set_image_bitmap_func ||
        !bitmap_create_ex_func || !bitmap_destroy_func || (!set_image_matrix_func && !transform_page_object_func) ||
        !generate_content_func) {
        LOGE("PdfiumExport: Missing raster image functions. InsertObj=%p NewImage=%p SetBitmap=%p SetMatrix=%p CreateBitmap=%p DestroyBitmap=%p Transform=%p Generate=%p",
             insert_page_object_func, new_image_object_func, set_image_bitmap_func,
             set_image_matrix_func, bitmap_create_ex_func, bitmap_destroy_func,
             transform_page_object_func, generate_content_func);
    }

    return get_annot_count_func != nullptr;
}

static constexpr int kMaxSafeAnnotCount = 100000;

static int get_safe_annot_count(void* page) {
    if (!get_annot_count_func || page == nullptr) return 0;
    int count = get_annot_count_func(page);
    if (count < 0 || count > kMaxSafeAnnotCount) {
        LOGE("Ignoring invalid annotation count: %d", count);
        return 0;
    }
    return count;
}

class ScopedPdfAnnot {
public:
    explicit ScopedPdfAnnot(void* annot) : annot_(annot) {}
    ~ScopedPdfAnnot() {
        if (annot_ && close_annot_func) {
            close_annot_func(annot_);
        }
    }

    ScopedPdfAnnot(const ScopedPdfAnnot&) = delete;
    ScopedPdfAnnot& operator=(const ScopedPdfAnnot&) = delete;

    ScopedPdfAnnot(ScopedPdfAnnot&& other) noexcept : annot_(other.annot_) {
        other.annot_ = nullptr;
    }

    ScopedPdfAnnot& operator=(ScopedPdfAnnot&& other) noexcept {
        if (this != &other) {
            if (annot_ && close_annot_func) {
                close_annot_func(annot_);
            }
            annot_ = other.annot_;
            other.annot_ = nullptr;
        }
        return *this;
    }

    void* get() const { return annot_; }

private:
    void* annot_;
};

static ScopedPdfAnnot get_annot_checked(void* page, jint index) {
    if (!get_annot_func || page == nullptr || index < 0) return ScopedPdfAnnot(nullptr);
    int count = get_safe_annot_count(page);
    if (index >= count) return ScopedPdfAnnot(nullptr);
    return ScopedPdfAnnot(get_annot_func(page, index));
}

// Bulk extraction for blazing fast formatting processing
extern "C" JNIEXPORT jfloatArray JNICALL
Java_io_github_fpqc_doxa_pdf_NativePdfiumBridge_getPageFontSizes(JNIEnv *env, jclass clazz, jlong textPagePtr, jint count) {
    std::lock_guard<std::recursive_mutex> lock(g_pdfium_mutex);
    if (!init_pdfium() || !get_font_size_func || textPagePtr == 0 || count <= 0) return nullptr;

    jfloatArray result = env->NewFloatArray(count);
    jfloat *fill = new jfloat[count];
    for(int i = 0; i < count; i++) {
        fill[i] = (jfloat)get_font_size_func(reinterpret_cast<void*>(textPagePtr), i);
    }
    env->SetFloatArrayRegion(result, 0, count, fill);
    delete[] fill;
    return result;
}

extern "C" JNIEXPORT jintArray JNICALL
Java_io_github_fpqc_doxa_pdf_NativePdfiumBridge_getPageFontWeights(JNIEnv *env, jclass clazz, jlong textPagePtr, jint count) {
    std::lock_guard<std::recursive_mutex> lock(g_pdfium_mutex);
    if (!init_pdfium() || !get_font_weight_func || textPagePtr == 0 || count <= 0) return nullptr;

    jintArray result = env->NewIntArray(count);
    jint *fill = new jint[count];
    for(int i = 0; i < count; i++) {
        fill[i] = (jint)get_font_weight_func(reinterpret_cast<void*>(textPagePtr), i);
    }
    env->SetIntArrayRegion(result, 0, count, fill);
    delete[] fill;
    return result;
}

extern "C" JNIEXPORT jintArray JNICALL
Java_io_github_fpqc_doxa_pdf_NativePdfiumBridge_getPageFontFlags(JNIEnv *env, jclass clazz, jlong textPagePtr, jint count) {
    std::lock_guard<std::recursive_mutex> lock(g_pdfium_mutex);
    if (!init_pdfium() || !get_font_info_func || textPagePtr == 0 || count <= 0) return nullptr;

    jintArray result = env->NewIntArray(count);
    jint *fill = new jint[count];
    for(int i = 0; i < count; i++) {
        int flags = 0;
        get_font_info_func(reinterpret_cast<void*>(textPagePtr), i, nullptr, 0, &flags);
        fill[i] = (jint)flags;
    }
    env->SetIntArrayRegion(result, 0, count, fill);
    delete[] fill;
    return result;
}

extern "C" JNIEXPORT jfloatArray JNICALL
Java_io_github_fpqc_doxa_pdf_NativePdfiumBridge_getPageCharBoxes(JNIEnv *env, jclass clazz, jlong textPagePtr, jint count) {
    std::lock_guard<std::recursive_mutex> lock(g_pdfium_mutex);
    if (!init_pdfium() || !get_char_box_func || textPagePtr == 0 || count <= 0) return nullptr;

    const int stride = 4;
    jfloatArray result = env->NewFloatArray(count * stride);
    jfloat *fill = new jfloat[count * stride];
    void* tp = reinterpret_cast<void*>(textPagePtr);
    for (int i = 0; i < count; i++) {
        double left = 0, right = 0, bottom = 0, top = 0;
        get_char_box_func(tp, i, &left, &right, &bottom, &top);
        fill[i * stride + 0] = (jfloat)left;
        fill[i * stride + 1] = (jfloat)bottom;
        fill[i * stride + 2] = (jfloat)right;
        fill[i * stride + 3] = (jfloat)top;
    }
    env->SetFloatArrayRegion(result, 0, count * stride, fill);
    delete[] fill;
    return result;
}

extern "C" JNIEXPORT jstring JNICALL
Java_io_github_fpqc_doxa_pdf_NativePdfiumBridge_getAnnotString(JNIEnv *env, jclass clazz, jlong pagePtr, jint index, jstring key) {
    std::lock_guard<std::recursive_mutex> lock(g_pdfium_mutex);
    if (!init_pdfium() || !get_annot_string_func || pagePtr == 0 || key == nullptr) return nullptr;

    void* page = reinterpret_cast<void*>(pagePtr);
    ScopedPdfAnnot annot = get_annot_checked(page, index);
    if (!annot.get()) return nullptr;

    const char* nativeKey = env->GetStringUTFChars(key, nullptr);
    if (!nativeKey) return nullptr;

    if (strcmp(nativeKey, "IRT") == 0) {
        if (get_linked_annot_func && close_annot_func) {
            void* parentAnnot = get_linked_annot_func(annot.get(), "IRT");
            if (parentAnnot) {
                unsigned long len = get_annot_string_func(parentAnnot, "NM", nullptr, 0);
                jstring result = nullptr;
                if (len > 2) {
                    std::vector<unsigned short> buffer(len / 2);
                    get_annot_string_func(parentAnnot, "NM", buffer.data(), len);
                    result = env->NewString(reinterpret_cast<const jchar*>(buffer.data()), (jsize)(buffer.size() - 1));
                }
                close_annot_func(parentAnnot);
                env->ReleaseStringUTFChars(key, nativeKey);
                return result;
            }
        }
        env->ReleaseStringUTFChars(key, nativeKey);
        return nullptr;
    }

    unsigned long len = get_annot_string_func(annot.get(), nativeKey, nullptr, 0);

    if (len <= 2) {
        env->ReleaseStringUTFChars(key, nativeKey);
        return nullptr;
    }

    std::vector<unsigned short> buffer(len / 2);
    get_annot_string_func(annot.get(), nativeKey, buffer.data(), len);

    jstring result = env->NewString(reinterpret_cast<const jchar*>(buffer.data()), (jsize)(buffer.size() - 1));

    env->ReleaseStringUTFChars(key, nativeKey);
    return result;
}

extern "C" JNIEXPORT jint JNICALL
Java_io_github_fpqc_doxa_pdf_NativePdfiumBridge_getPageObjectCount(JNIEnv *env, jclass clazz, jlong pagePtr) {
    std::lock_guard<std::recursive_mutex> lock(g_pdfium_mutex);
    if (!init_pdfium() || !count_objects_func || pagePtr == 0) return 0;
    return count_objects_func(reinterpret_cast<void*>(pagePtr));
}

extern "C" JNIEXPORT jint JNICALL
Java_io_github_fpqc_doxa_pdf_NativePdfiumBridge_getPageObjectType(JNIEnv *env, jclass clazz, jlong pagePtr, jint index) {
    std::lock_guard<std::recursive_mutex> lock(g_pdfium_mutex);
    if (!init_pdfium() || !get_object_func || !get_object_type_func || pagePtr == 0 || index < 0) return 0;
    void* obj = get_object_func(reinterpret_cast<void*>(pagePtr), index);
    return obj ? get_object_type_func(obj) : 0;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_io_github_fpqc_doxa_pdf_NativePdfiumBridge_getPageObjectBoundingBox(JNIEnv *env, jclass clazz, jlong pagePtr, jint index, jfloatArray outRect) {
    std::lock_guard<std::recursive_mutex> lock(g_pdfium_mutex);
    if (!init_pdfium() || !get_object_func || !get_object_bounds_func || pagePtr == 0 || index < 0 || outRect == nullptr) return JNI_FALSE;
    void* obj = get_object_func(reinterpret_cast<void*>(pagePtr), index);
    if (!obj) return JNI_FALSE;

    float left = 0, bottom = 0, right = 0, top = 0;
    if (get_object_bounds_func(obj, &left, &bottom, &right, &top)) {
        jfloat rect[4] = {left, bottom, right, top};
        env->SetFloatArrayRegion(outRect, 0, 4, rect);
        return JNI_TRUE;
    }
    return JNI_FALSE;
}

extern "C" JNIEXPORT jintArray JNICALL
Java_io_github_fpqc_doxa_pdf_NativePdfiumBridge_extractImagePixels(JNIEnv *env, jclass clazz, jlong pagePtr, jint index, jintArray dimens) {
    std::lock_guard<std::recursive_mutex> lock(g_pdfium_mutex);
    if (!init_pdfium() || !get_object_func || !get_object_type_func || !get_image_bitmap_func ||
        !bitmap_get_width_func || !bitmap_get_height_func || !bitmap_get_stride_func ||
        !bitmap_get_buffer_func || !bitmap_destroy_func ||
        pagePtr == 0 || index < 0 || dimens == nullptr) {
        return nullptr;
    }

    void* obj = get_object_func(reinterpret_cast<void*>(pagePtr), index);
    if (!obj || get_object_type_func(obj) != 3) return nullptr; // 3 = FPDF_PAGEOBJ_IMAGE

    void* bmp = get_image_bitmap_func(obj);
    if (!bmp) return nullptr;

    int w = bitmap_get_width_func(bmp);
    int h = bitmap_get_height_func(bmp);
    int stride = bitmap_get_stride_func(bmp);
    uint8_t* buffer = (uint8_t*)bitmap_get_buffer_func(bmp);

    if (!buffer || w <= 0 || h <= 0) {
        bitmap_destroy_func(bmp);
        return nullptr;
    }

    jintArray result = env->NewIntArray(w * h);
    jint* pixels = new jint[w * h];
    int bpp = stride / w;

    for (int y = 0; y < h; y++) {
        uint8_t* row = buffer + y * stride;
        for (int x = 0; x < w; x++) {
            uint8_t r = 0, g = 0, b = 0, a = 255;
            if (bpp >= 3) {
                b = row[x * bpp + 0];
                g = row[x * bpp + 1];
                r = row[x * bpp + 2];
                if (bpp >= 4) a = row[x * bpp + 3];
            } else if (bpp == 1) {
                r = g = b = row[x];
            }
            // Pack pixels for Android ARGB_8888
            pixels[y * w + x] = (a << 24) | (r << 16) | (g << 8) | b;
        }
    }

    env->SetIntArrayRegion(result, 0, w * h, pixels);
    delete[] pixels;
    bitmap_destroy_func(bmp);

    jint dims[2] = {w, h};
    env->SetIntArrayRegion(dimens, 0, 2, dims);

    return result;
}

static constexpr int kPdfAnnotText = 1;
static constexpr int kPdfAnnotHighlight = 9;
static constexpr int kPdfAnnotUnderline = 10;
static constexpr int kPdfAnnotSquiggly = 11;
static constexpr int kPdfAnnotStrikeOut = 12;
static constexpr int kPdfAnnotInk = 15;
static constexpr int kAnnotColor = 0;
static constexpr int kAnnotFlagPrint = 1 << 2;
static constexpr unsigned long kPdfNoIncremental = 1 << 1;
static constexpr int kPdfBitmapBgra = 4;

struct PdfiumFileWriter {
    FPDF_FILEWRITE_BRIDGE base;
    FILE* file;
};

static int normalize_text_markup_subtype(int subtype) {
    switch (subtype) {
        case kPdfAnnotUnderline:
        case kPdfAnnotSquiggly:
        case kPdfAnnotStrikeOut:
        case kPdfAnnotHighlight:
            return subtype;
        default:
            return kPdfAnnotHighlight;
    }
}

static int write_pdf_block(FPDF_FILEWRITE_BRIDGE* self, const void* data, unsigned long size) {
    auto* writer = reinterpret_cast<PdfiumFileWriter*>(self);
    if (!writer || !writer->file || !data) return 0;
    return fwrite(data, 1, size, writer->file) == size ? 1 : 0;
}

static std::vector<jint> read_int_array(JNIEnv* env, jintArray array) {
    std::vector<jint> values;
    if (!array) return values;
    jsize length = env->GetArrayLength(array);
    values.resize(length);
    if (length > 0) env->GetIntArrayRegion(array, 0, length, values.data());
    return values;
}

static std::vector<jfloat> read_float_array(JNIEnv* env, jfloatArray array) {
    std::vector<jfloat> values;
    if (!array) return values;
    jsize length = env->GetArrayLength(array);
    values.resize(length);
    if (length > 0) env->GetFloatArrayRegion(array, 0, length, values.data());
    return values;
}

static std::string jstring_to_utf8(JNIEnv* env, jstring value) {
    if (!value) return "";
    const char* chars = env->GetStringUTFChars(value, nullptr);
    if (!chars) return "";
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

static int object_array_length(JNIEnv* env, jobjectArray array) {
    return array ? env->GetArrayLength(array) : 0;
}

static bool set_annot_string_from_jstring(JNIEnv* env, void* annot, const char* key, jstring value) {
    if (!set_annot_string_value_func || !annot || !key || !value) return false;
    jsize length = env->GetStringLength(value);
    const jchar* chars = env->GetStringChars(value, nullptr);
    if (!chars) return false;

    std::vector<unsigned short> wide(static_cast<size_t>(length) + 1);
    for (jsize i = 0; i < length; i++) {
        wide[static_cast<size_t>(i)] = static_cast<unsigned short>(chars[i]);
    }
    wide[static_cast<size_t>(length)] = 0;
    env->ReleaseStringChars(value, chars);

    return set_annot_string_value_func(annot, key, wide.data()) != 0;
}

static bool set_annot_string_from_array(JNIEnv* env, void* annot, const char* key, jobjectArray array, size_t index) {
    if (!array) return false;
    jsize length = env->GetArrayLength(array);
    if (index >= static_cast<size_t>(length)) return false;

    auto value = static_cast<jstring>(env->GetObjectArrayElement(array, static_cast<jsize>(index)));
    if (!value) return false;
    if (env->GetStringLength(value) <= 0) {
        env->DeleteLocalRef(value);
        return false;
    }
    bool result = set_annot_string_from_jstring(env, annot, key, value);
    env->DeleteLocalRef(value);
    return result;
}

static bool set_annot_string_from_ascii(void* annot, const char* key, const std::string& value) {
    if (!set_annot_string_value_func || !annot || !key) return false;
    std::vector<unsigned short> wide(value.size() + 1);
    for (size_t i = 0; i < value.size(); i++) {
        wide[i] = static_cast<unsigned short>(static_cast<unsigned char>(value[i]));
    }
    wide[value.size()] = 0;
    return set_annot_string_value_func(annot, key, wide.data()) != 0;
}

static bool set_annot_ap_from_jstring(JNIEnv* env, void* annot, int appearance_mode, jstring value) {
    if (!set_annot_ap_func || !annot || !value) return false;
    jsize length = env->GetStringLength(value);
    const jchar* chars = env->GetStringChars(value, nullptr);
    if (!chars) return false;

    std::vector<unsigned short> wide(static_cast<size_t>(length) + 1);
    for (jsize i = 0; i < length; i++) {
        wide[static_cast<size_t>(i)] = static_cast<unsigned short>(chars[i]);
    }
    wide[static_cast<size_t>(length)] = 0;
    env->ReleaseStringChars(value, chars);

    return set_annot_ap_func(annot, appearance_mode, wide.data()) != 0;
}

static bool set_annot_ap_from_array(JNIEnv* env, void* annot, int appearance_mode, jobjectArray array, size_t index) {
    if (!array) return false;
    jsize length = env->GetArrayLength(array);
    if (index >= static_cast<size_t>(length)) return false;

    auto value = static_cast<jstring>(env->GetObjectArrayElement(array, static_cast<jsize>(index)));
    if (!value) return false;
    if (env->GetStringLength(value) <= 0) {
        env->DeleteLocalRef(value);
        return false;
    }
    bool result = set_annot_ap_from_jstring(env, annot, appearance_mode, value);
    env->DeleteLocalRef(value);
    return result;
}

static void argb_to_rgba(jint color, unsigned int* r, unsigned int* g, unsigned int* b, unsigned int* a) {
    unsigned int argb = static_cast<unsigned int>(color);
    *a = (argb >> 24) & 0xFF;
    *r = (argb >> 16) & 0xFF;
    *g = (argb >> 8) & 0xFF;
    *b = argb & 0xFF;
}

static float clamp_unit(float value) {
    if (!std::isfinite(value)) return 0.0f;
    if (value < 0.0f) return 0.0f;
    if (value > 1.0f) return 1.0f;
    return value;
}

// Mirrors sharedPdfExportGeometry.kt: FPDFPage_GetRotation returns quarter-turns CW.
static int page_rotation_code(void* page) {
    if (!get_page_rotation_func) return -1;
    return get_page_rotation_func(page);
}

static int page_rotation_degrees(void* page) {
    switch (page_rotation_code(page)) {
        case 1: return 90;
        case 2: return 180;
        case 3: return 270;
        default: return 0;
    }
}

static bool normalize_rotation_degrees(int rotation_degrees, int* out) {
    int normalized = rotation_degrees % 360;
    if (normalized < 0) normalized += 360;
    if (normalized != 0 && normalized != 90 && normalized != 180 && normalized != 270) {
        return false;
    }
    *out = normalized;
    return true;
}

// PDFium resolves inherited boxes and the intersection of MediaBox and CropBox.
// The lower-left offset is in unrotated PDF points, even when /Rotate swaps the axes.
static bool visible_page_bounds(void* page, FS_RECTF_BRIDGE& bounds) {
    return get_page_bounds_func && get_page_bounds_func(page, &bounds) &&
           std::isfinite(bounds.left) && std::isfinite(bounds.bottom) &&
           std::isfinite(bounds.right) && std::isfinite(bounds.top) &&
           bounds.right > bounds.left && bounds.top > bounds.bottom;
}

// Display to unrotated visible-box coordinates (y-up), relative to its lower left.
static bool display_point_to_mediabox(
        float x_norm,
        float y_norm,
        float display_width,
        float display_height,
        int rotation_degrees,
        float* out_x,
        float* out_y) {
    if (display_width <= 0.0f || display_height <= 0.0f || !out_x || !out_y) return false;
    int rotation = 0;
    if (!normalize_rotation_degrees(rotation_degrees, &rotation)) return false;
    const float dx = clamp_unit(x_norm) * display_width;
    const float dy = clamp_unit(y_norm) * display_height;
    const bool swap = rotation == 90 || rotation == 270;
    const float mediabox_width = swap ? display_height : display_width;
    const float mediabox_height = swap ? display_width : display_height;
    switch (rotation) {
        case 0:
            *out_x = dx;
            *out_y = display_height - dy;
            return true;
        case 90:
            *out_x = dy;
            *out_y = dx;
            return true;
        case 180:
            *out_x = display_width - dx;
            *out_y = dy;
            return true;
        default:
            *out_x = mediabox_width - dy;
            *out_y = mediabox_height - dx;
            return true;
    }
}

struct ImageMatrixBridge {
    double a, b, c, d, e, f;
};

// Mirrors sharedPdfRasterImageMatrix.
static bool display_rect_to_image_matrix(
        float left,
        float top,
        float right,
        float bottom,
        float display_width,
        float display_height,
        int rotation_degrees,
        ImageMatrixBridge* out) {
    if (!out || display_width <= 0.0f || display_height <= 0.0f) return false;
    int rotation = 0;
    if (!normalize_rotation_degrees(rotation_degrees, &rotation)) return false;
    const float dx0 = std::min(clamp_unit(left), clamp_unit(right)) * display_width;
    const float dx1 = std::max(clamp_unit(left), clamp_unit(right)) * display_width;
    const float dy0 = std::min(clamp_unit(top), clamp_unit(bottom)) * display_height;
    const float dy1 = std::max(clamp_unit(top), clamp_unit(bottom)) * display_height;
    const float width = dx1 - dx0;
    const float height = dy1 - dy0;
    if (width <= 0.0f || height <= 0.0f) return false;
    const bool swap = rotation == 90 || rotation == 270;
    const float mediabox_width = swap ? display_height : display_width;
    const float mediabox_height = swap ? display_width : display_height;
    const float display_left = dx0;
    const float display_bottom = display_height - dy1;
    switch (rotation) {
        case 0:
            *out = ImageMatrixBridge{width, 0.0, 0.0, height, display_left, display_bottom};
            return true;
        case 90:
            *out = ImageMatrixBridge{
                    0.0, width, -height, 0.0, mediabox_width - display_bottom, display_left};
            return true;
        case 180:
            *out = ImageMatrixBridge{
                    -width, 0.0, 0.0, -height, mediabox_width - display_left,
                    display_height - display_bottom};
            return true;
        default:
            *out = ImageMatrixBridge{
                    0.0, -width, height, 0.0, display_bottom, mediabox_height - display_left};
            return true;
    }
}

static FS_RECTF_BRIDGE make_pdf_rect(float left, float top, float right, float bottom, float padding) {
    float l = std::min(left, right) - padding;
    float r = std::max(left, right) + padding;
    float t = std::max(top, bottom) + padding;
    float b = std::min(top, bottom) - padding;
    return FS_RECTF_BRIDGE{l, t, r, b};
}

static FS_RECTF_BRIDGE make_pdf_comment_rect(
        float anchorRight,
        float anchorTop,
        const FS_RECTF_BRIDGE& box) {
    const float width = box.right - box.left;
    const float height = box.top - box.bottom;
    const float icon = std::min({width, height, 18.0f, std::max(10.0f, width * 0.03f)});
    const float left = std::max(box.left, std::min(anchorRight + 2.0f, box.right - icon));
    const float top = std::min(box.top, std::max(anchorTop, box.bottom + icon));
    return make_pdf_rect(left, top, left + icon, top - icon, 0.0f);
}

static float get_page_width_bridge(void* page) {
    if (get_page_width_func) return get_page_width_func(page);
    if (get_page_width_double_func) return static_cast<float>(get_page_width_double_func(page));
    return 0.0f;
}

static float get_page_height_bridge(void* page) {
    if (get_page_height_func) return get_page_height_func(page);
    if (get_page_height_double_func) return static_cast<float>(get_page_height_double_func(page));
    return 0.0f;
}

static bool validate_export_functions() {
    return load_document_func &&
           close_document_func &&
           get_page_count_func &&
           load_page_func &&
           close_page_func &&
           (get_page_width_func || get_page_width_double_func) &&
           (get_page_height_func || get_page_height_double_func) &&
           create_annot_func &&
           close_annot_func &&
           set_annot_rect_func &&
           set_annot_color_func &&
           set_annot_border_func &&
           set_annot_string_value_func &&
           add_ink_stroke_func &&
           append_attachment_points_func &&
           save_as_copy_func;
}

static bool validate_raster_image_functions() {
    return insert_page_object_func &&
           new_image_object_func &&
           set_image_bitmap_func &&
           bitmap_create_ex_func &&
           bitmap_destroy_func &&
           (set_image_matrix_func || transform_page_object_func) &&
           generate_content_func;
}

static bool insert_page_object_or_destroy(void* page, void* object) {
    if (!page || !object || !insert_page_object_func) {
        if (object && destroy_page_object_func) destroy_page_object_func(object);
        return false;
    }
    insert_page_object_func(page, object);
    return true;
}

// Rotated display size (points) and quarter-turn code per page.
//
// The annotation export renders/carries ink coordinates in normalized display space and
// the export bridge maps them into page space. Kotlin needs the very same page size and
// rotation to build the matching /AP appearance stream, so it reads them from the same
// document here instead of trusting PdfRenderer's page dimensions.
// Returns [width, height, rotationDegrees, left, bottom] per page, or null when unavailable.
extern "C" JNIEXPORT jfloatArray JNICALL
Java_io_github_fpqc_doxa_pdf_NativePdfiumBridge_readPageGeometry(
        JNIEnv *env,
        jclass clazz,
        jstring sourcePath) {
    std::lock_guard<std::recursive_mutex> lock(g_pdfium_mutex);

    if (!init_pdfium() || !load_document_func || !close_document_func ||
        !get_page_count_func || !load_page_func || !close_page_func ||
        (!get_page_width_func && !get_page_width_double_func) ||
        (!get_page_height_func && !get_page_height_double_func)) {
        LOGE("PdfiumExport: Page geometry functions are unavailable.");
        return nullptr;
    }

    std::string source = jstring_to_utf8(env, sourcePath);
    if (source.empty()) return nullptr;

    void* document = load_document_func(source.c_str(), nullptr);
    if (!document) {
        LOGE("PdfiumExport: Failed to load source PDF for page geometry.");
        return nullptr;
    }

    const int pageCount = std::max(0, get_page_count_func(document));
    std::vector<jfloat> geometry;
    geometry.reserve(static_cast<size_t>(pageCount) * 5);
    for (int pageIndex = 0; pageIndex < pageCount; pageIndex++) {
        void* page = load_page_func(document, pageIndex);
        // Never shift subsequent page indices when a page cannot be loaded.
        if (!page) {
            close_document_func(document);
            return nullptr;
        }
        FS_RECTF_BRIDGE bounds{};
        const float width = get_page_width_bridge(page);
        const float height = get_page_height_bridge(page);
        if (!visible_page_bounds(page, bounds) || !std::isfinite(width) || !std::isfinite(height) ||
            width <= 0 || height <= 0) {
            close_page_func(page);
            close_document_func(document);
            return nullptr;
        }
        geometry.insert(geometry.end(), {width, height, static_cast<float>(page_rotation_degrees(page)),
                                         bounds.left, bounds.bottom});
        close_page_func(page);
    }
    close_document_func(document);

    if (geometry.empty()) return nullptr;
    jfloatArray result = env->NewFloatArray(static_cast<jsize>(geometry.size()));
    if (!result) return nullptr;
    env->SetFloatArrayRegion(
            result, 0, static_cast<jsize>(geometry.size()), geometry.data());
    return result;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_io_github_fpqc_doxa_pdf_NativePdfiumBridge_exportAnnotatedPdf(
        JNIEnv *env,
        jclass clazz,
        jstring sourcePath,
        jstring destPath,
        jintArray insertedPagesArray,
        jintArray inkPageIndicesArray,
        jintArray inkTypesArray,
        jintArray inkColorsArray,
        jfloatArray inkStrokeWidthsArray,
        jintArray inkPointOffsetsArray,
        jintArray inkPointCountsArray,
        jfloatArray inkPointsArray,
        jobjectArray inkNamesArray,
        jobjectArray inkContentsArray,
        jobjectArray inkAppearancesArray,
        jintArray rasterPageIndicesArray,
        jfloatArray rasterBoundsArray,
        jintArray rasterWidthsArray,
        jintArray rasterHeightsArray,
        jintArray rasterPixelOffsetsArray,
        jintArray rasterPixelsArray,
        jintArray highlightPageIndicesArray,
        jintArray highlightSubtypesArray,
        jintArray highlightColorsArray,
        jintArray highlightRectOffsetsArray,
        jintArray highlightRectCountsArray,
        jfloatArray highlightRectsArray,
        jobjectArray highlightNamesArray,
        jobjectArray highlightContentsArray,
        jintArray highlightCommentOffsetsArray,
        jintArray highlightCommentCountsArray,
        jintArray highlightCommentParentIndicesArray,
        jobjectArray highlightCommentNamesArray,
        jobjectArray highlightCommentAuthorsArray,
        jobjectArray highlightCommentContentsArray,
        jobjectArray highlightCommentCreatedDatesArray,
        jobjectArray highlightCommentModifiedDatesArray) {
    std::lock_guard<std::recursive_mutex> lock(g_pdfium_mutex);

    if (!init_pdfium() || !validate_export_functions()) {
        LOGE("PdfiumExport: PDFium export functions are unavailable.");
        return JNI_FALSE;
    }

    std::string source = jstring_to_utf8(env, sourcePath);
    std::string dest = jstring_to_utf8(env, destPath);
    if (source.empty() || dest.empty()) {
        LOGE("PdfiumExport: Missing source or destination path.");
        return JNI_FALSE;
    }

    std::vector<jint> inkPageIndices = read_int_array(env, inkPageIndicesArray);
    std::vector<jint> inkTypes = read_int_array(env, inkTypesArray);
    std::vector<jint> inkColors = read_int_array(env, inkColorsArray);
    std::vector<jfloat> inkStrokeWidths = read_float_array(env, inkStrokeWidthsArray);
    std::vector<jint> inkPointOffsets = read_int_array(env, inkPointOffsetsArray);
    std::vector<jint> inkPointCounts = read_int_array(env, inkPointCountsArray);
    std::vector<jfloat> inkPoints = read_float_array(env, inkPointsArray);

    std::vector<jint> rasterPageIndices = read_int_array(env, rasterPageIndicesArray);
    std::vector<jfloat> rasterBounds = read_float_array(env, rasterBoundsArray);
    std::vector<jint> rasterWidths = read_int_array(env, rasterWidthsArray);
    std::vector<jint> rasterHeights = read_int_array(env, rasterHeightsArray);
    std::vector<jint> rasterPixelOffsets = read_int_array(env, rasterPixelOffsetsArray);
    jsize rasterPixelsLength = rasterPixelsArray ? env->GetArrayLength(rasterPixelsArray) : 0;
    if (!rasterPageIndices.empty() && !validate_raster_image_functions()) {
        LOGE("PdfiumExport: Raster image export functions are unavailable.");
        return JNI_FALSE;
    }
    if (!rasterPageIndices.empty() && rasterPixelsLength <= 0) {
        LOGE("PdfiumExport: Raster image payload is missing pixels.");
        return JNI_FALSE;
    }

    std::vector<jint> highlightPageIndices = read_int_array(env, highlightPageIndicesArray);
    std::vector<jint> highlightSubtypes = read_int_array(env, highlightSubtypesArray);
    std::vector<jint> highlightColors = read_int_array(env, highlightColorsArray);
    std::vector<jint> highlightRectOffsets = read_int_array(env, highlightRectOffsetsArray);
    std::vector<jint> highlightRectCounts = read_int_array(env, highlightRectCountsArray);
    std::vector<jfloat> highlightRects = read_float_array(env, highlightRectsArray);
    std::vector<jint> highlightCommentOffsets = read_int_array(env, highlightCommentOffsetsArray);
    std::vector<jint> highlightCommentCounts = read_int_array(env, highlightCommentCountsArray);
    std::vector<jint> highlightCommentParentIndices = read_int_array(env, highlightCommentParentIndicesArray);
    const int highlightCommentNamesLength = object_array_length(env, highlightCommentNamesArray);
    const int highlightCommentAuthorsLength = object_array_length(env, highlightCommentAuthorsArray);
    const int highlightCommentContentsLength = object_array_length(env, highlightCommentContentsArray);
    const int highlightCommentCreatedDatesLength = object_array_length(env, highlightCommentCreatedDatesArray);
    const int highlightCommentModifiedDatesLength = object_array_length(env, highlightCommentModifiedDatesArray);

    void* document = load_document_func(source.c_str(), nullptr);
    if (!document) {
        LOGE("PdfiumExport: Failed to load source PDF.");
        return JNI_FALSE;
    }

    int pageCount = get_page_count_func(document);
    // Insert into PDFium's in-memory copy only. The source is never opened
    // for writing. Each triple uses the final display index, width and height.
    const auto blanks = read_int_array(env, insertedPagesArray);
    if (env->ExceptionCheck() || blanks.size() % 3 != 0) {
        close_document_func(document);
        return JNI_FALSE;
    }
    if (!blanks.empty()) {
        using NewPage = void* (*)(void*, int, double, double);
        auto newPage = reinterpret_cast<NewPage>(dlsym(pdfium_handle, "FPDFPage_New"));
        int previous = -1;
        for (size_t i = 0; i < blanks.size(); i += 3) {
            const int index = blanks[i], width = blanks[i + 1], height = blanks[i + 2];
            if (!newPage || index <= previous || index > pageCount || width <= 0 || height <= 0) {
                close_document_func(document);
                return JNI_FALSE;
            }
            void* blank = newPage(document, index, width, height);
            if (!blank) {
                close_document_func(document);
                return JNI_FALSE;
            }
            close_page_func(blank);
            previous = index;
            ++pageCount;
        }
        if (get_page_count_func(document) != pageCount) {
            close_document_func(document);
            return JNI_FALSE;
        }
    }
    bool hadFailure = false;
    jint* rasterPixels = nullptr;
    std::vector<void*> rasterBitmapsToDestroy;
    auto releaseRasterResources = [&]() {
        for (void* bitmap : rasterBitmapsToDestroy) {
            if (bitmap && bitmap_destroy_func) {
                bitmap_destroy_func(bitmap);
            }
        }
        rasterBitmapsToDestroy.clear();
        if (rasterPixels) {
            env->ReleaseIntArrayElements(rasterPixelsArray, rasterPixels, JNI_ABORT);
            rasterPixels = nullptr;
        }
    };

    if (!rasterPageIndices.empty()) {
        rasterPixels = env->GetIntArrayElements(rasterPixelsArray, nullptr);
        if (!rasterPixels) {
            LOGE("PdfiumExport: Unable to access raster image pixels.");
            close_document_func(document);
            return JNI_FALSE;
        }
    }

    for (size_t i = 0; i < inkPageIndices.size(); i++) {
        if (i >= inkTypes.size() || i >= inkColors.size() || i >= inkStrokeWidths.size() ||
            i >= inkPointOffsets.size() || i >= inkPointCounts.size()) {
            hadFailure = true;
            break;
        }

        int pageIndex = inkPageIndices[i];
        int pointOffset = inkPointOffsets[i];
        int pointCount = inkPointCounts[i];
        // Single-point taps export as zero-length ink strokes (dot). Empty
        // point lists are invalid; PDFium still needs at least one point.
        if (pageIndex < 0 || pageIndex >= pageCount || pointOffset < 0 || pointCount < 1 ||
            (pointOffset + pointCount) * 2 > static_cast<int>(inkPoints.size())) {
            hadFailure = true;
            continue;
        }

        void* page = load_page_func(document, pageIndex);
        if (!page) {
            hadFailure = true;
            continue;
        }

        float pageWidth = get_page_width_bridge(page);
        float pageHeight = get_page_height_bridge(page);
        FS_RECTF_BRIDGE bounds{};
        if (pageWidth <= 0.0f || pageHeight <= 0.0f || !visible_page_bounds(page, bounds)) {
            close_page_func(page);
            hadFailure = true;
            continue;
        }
        const int rotationDegrees = page_rotation_degrees(page);

        void* annot = create_annot_func(page, kPdfAnnotInk);
        if (!annot) {
            close_page_func(page);
            hadFailure = true;
            continue;
        }

        std::vector<FS_POINTF_BRIDGE> points;
        points.reserve(static_cast<size_t>(pointCount));
        float minX = 0.0f;
        float maxX = 0.0f;
        float minY = 0.0f;
        float maxY = 0.0f;

        for (int j = 0; j < pointCount; j++) {
            int sourceIndex = (pointOffset + j) * 2;
            float x = 0.0f;
            float y = 0.0f;
            if (!display_point_to_mediabox(
                    inkPoints[sourceIndex],
                    inkPoints[sourceIndex + 1],
                    pageWidth,
                    pageHeight,
                    rotationDegrees,
                    &x,
                    &y)) {
                hadFailure = true;
                break;
            }
            x += bounds.left;
            y += bounds.bottom;
            points.push_back(FS_POINTF_BRIDGE{x, y});
            if (j == 0) {
                minX = maxX = x;
                minY = maxY = y;
            } else {
                minX = std::min(minX, x);
                maxX = std::max(maxX, x);
                minY = std::min(minY, y);
                maxY = std::max(maxY, y);
            }
        }
        if (points.size() != static_cast<size_t>(pointCount)) {
            close_annot_func(annot);
            close_page_func(page);
            hadFailure = true;
            continue;
        }

        float strokeWidth = std::max(0.25f, inkStrokeWidths[i] * pageWidth);
        FS_RECTF_BRIDGE rect = make_pdf_rect(minX, maxY, maxX, minY, strokeWidth * 1.5f);
        set_annot_rect_func(annot, &rect);

        // Kotlin resolved the dict colour (sharedPdfInkAnnotationDictColorArgb): the alpha
        // always lands below 1 so PDFium attaches the appearance /Resources Apple
        // renderers need; the /AP stream carries the true export colour.
        unsigned int r, g, b, a;
        argb_to_rgba(inkColors[i], &r, &g, &b, &a);
        set_annot_color_func(annot, kAnnotColor, r, g, b, a);
        set_annot_border_func(annot, 0.0f, 0.0f, strokeWidth);
        if (set_annot_flags_func) set_annot_flags_func(annot, kAnnotFlagPrint);

        if (add_ink_stroke_func(annot, points.data(), points.size()) < 0) {
            hadFailure = true;
        }

        set_annot_string_from_array(env, annot, "NM", inkNamesArray, i);
        set_annot_string_from_array(env, annot, "Contents", inkContentsArray, i);
        // Preview.app draws the annotation border rectangle when /AP is missing
        // and does not rebuild the path from /InkList. SetBorder clears any
        // existing appearance, so install the stroke stream after the border.
        set_annot_ap_from_array(env, annot, 0 /* Normal */, inkAppearancesArray, i);
        if (generate_content_func) generate_content_func(page);
        close_annot_func(annot);
        close_page_func(page);
    }

    for (size_t i = 0; i < highlightPageIndices.size(); i++) {
        if (i >= highlightSubtypes.size() || i >= highlightColors.size() || i >= highlightRectOffsets.size() || i >= highlightRectCounts.size()) {
            hadFailure = true;
            break;
        }

        int pageIndex = highlightPageIndices[i];
        int rectOffset = highlightRectOffsets[i];
        int rectCount = highlightRectCounts[i];
        if (pageIndex < 0 || pageIndex >= pageCount || rectOffset < 0 || rectCount <= 0 ||
            (rectOffset + rectCount) * 4 > static_cast<int>(highlightRects.size())) {
            hadFailure = true;
            continue;
        }

        void* page = load_page_func(document, pageIndex);
        if (!page) {
            hadFailure = true;
            continue;
        }

        float pageWidth = get_page_width_bridge(page);
        float pageHeight = get_page_height_bridge(page);
        FS_RECTF_BRIDGE bounds{};
        if (pageWidth <= 0.0f || pageHeight <= 0.0f || !visible_page_bounds(page, bounds)) {
            close_page_func(page);
            hadFailure = true;
            continue;
        }
        const int rotationDegrees = page_rotation_degrees(page);

        std::vector<FS_QUADPOINTSF_BRIDGE> quads;
        quads.reserve(static_cast<size_t>(rectCount));
        float unionLeft = 0.0f;
        float unionRight = 0.0f;
        float unionTop = 0.0f;
        float unionBottom = 0.0f;

        for (int j = 0; j < rectCount; j++) {
            int sourceIndex = (rectOffset + j) * 4;
            float left = std::min(highlightRects[sourceIndex], highlightRects[sourceIndex + 2]);
            float right = std::max(highlightRects[sourceIndex], highlightRects[sourceIndex + 2]);
            float top = std::min(highlightRects[sourceIndex + 1], highlightRects[sourceIndex + 3]);
            float bottom = std::max(highlightRects[sourceIndex + 1], highlightRects[sourceIndex + 3]);
            if (right <= left || bottom <= top) continue;

            float cornersX[4];
            float cornersY[4];
            const float xs[2] = {left, right};
            const float ys[2] = {top, bottom};
            bool mappedAll = true;
            int corner = 0;
            for (float xNorm : xs) {
                for (float yNorm : ys) {
                    if (!display_point_to_mediabox(
                            xNorm, yNorm, pageWidth, pageHeight, rotationDegrees,
                            &cornersX[corner], &cornersY[corner])) {
                        mappedAll = false;
                        break;
                    }
                    cornersX[corner] += bounds.left;
                    cornersY[corner] += bounds.bottom;
                    corner++;
                }
                if (!mappedAll) break;
            }
            if (!mappedAll) continue;

            float pdfLeft = cornersX[0];
            float pdfRight = cornersX[0];
            float pdfTop = cornersY[0];
            float pdfBottom = cornersY[0];
            for (int k = 1; k < 4; k++) {
                pdfLeft = std::min(pdfLeft, cornersX[k]);
                pdfRight = std::max(pdfRight, cornersX[k]);
                pdfTop = std::max(pdfTop, cornersY[k]);
                pdfBottom = std::min(pdfBottom, cornersY[k]);
            }
            if (pdfRight <= pdfLeft || pdfTop <= pdfBottom) continue;

            quads.push_back(FS_QUADPOINTSF_BRIDGE{pdfLeft, pdfTop, pdfRight, pdfTop, pdfLeft, pdfBottom, pdfRight, pdfBottom});
            if (quads.size() == 1) {
                unionLeft = pdfLeft;
                unionRight = pdfRight;
                unionTop = pdfTop;
                unionBottom = pdfBottom;
            } else {
                unionLeft = std::min(unionLeft, pdfLeft);
                unionRight = std::max(unionRight, pdfRight);
                unionTop = std::max(unionTop, pdfTop);
                unionBottom = std::min(unionBottom, pdfBottom);
            }
        }

        if (quads.empty()) {
            close_page_func(page);
            hadFailure = true;
            continue;
        }

        int highlightSubtype = normalize_text_markup_subtype(highlightSubtypes[i]);
        void* annot = create_annot_func(page, highlightSubtype);
        if (!annot) {
            close_page_func(page);
            hadFailure = true;
            continue;
        }

        for (const FS_QUADPOINTSF_BRIDGE& quad : quads) {
            if (!append_attachment_points_func(annot, &quad)) {
                hadFailure = true;
            }
        }
        FS_RECTF_BRIDGE rect = make_pdf_rect(unionLeft, unionTop, unionRight, unionBottom, 1.0f);
        set_annot_rect_func(annot, &rect);

        // Kotlin already burned the markup colour down to the on-screen render alpha
        // (sharedPdfHighlightExportColorArgb).
        unsigned int r, g, b, a;
        argb_to_rgba(highlightColors[i], &r, &g, &b, &a);
        set_annot_color_func(annot, kAnnotColor, r, g, b, a);
        if (set_annot_flags_func) set_annot_flags_func(annot, kAnnotFlagPrint);

        set_annot_string_from_array(env, annot, "NM", highlightNamesArray, i);
        set_annot_string_from_array(env, annot, "Contents", highlightContentsArray, i);

        int commentOffset = i < highlightCommentOffsets.size() ? highlightCommentOffsets[i] : 0;
        int commentCount = i < highlightCommentCounts.size() ? highlightCommentCounts[i] : 0;
        bool commentPayloadValid = commentCount <= 0 ||
            (commentOffset >= 0 &&
             commentOffset + commentCount <= static_cast<int>(highlightCommentParentIndices.size()) &&
             commentOffset + commentCount <= highlightCommentNamesLength &&
             commentOffset + commentCount <= highlightCommentAuthorsLength &&
             commentOffset + commentCount <= highlightCommentContentsLength &&
             commentOffset + commentCount <= highlightCommentCreatedDatesLength &&
             commentOffset + commentCount <= highlightCommentModifiedDatesLength);
        if (!commentPayloadValid) {
            hadFailure = true;
            commentCount = 0;
        }

        std::vector<void*> commentAnnots;
        commentAnnots.resize(static_cast<size_t>(std::max(0, commentCount)), nullptr);
        for (int commentIndex = 0; commentIndex < commentCount; commentIndex++) {
            int globalCommentIndex = commentOffset + commentIndex;
            void* commentAnnot = create_annot_func(page, kPdfAnnotText);
            if (!commentAnnot) {
                hadFailure = true;
                continue;
            }
            commentAnnots[static_cast<size_t>(commentIndex)] = commentAnnot;

            FS_RECTF_BRIDGE commentRect = make_pdf_comment_rect(unionRight, unionTop, bounds);
            set_annot_rect_func(commentAnnot, &commentRect);
            set_annot_color_func(commentAnnot, kAnnotColor, r, g, b, 255);
            if (set_annot_flags_func) set_annot_flags_func(commentAnnot, kAnnotFlagPrint);
            set_annot_string_from_array(env, commentAnnot, "NM", highlightCommentNamesArray, globalCommentIndex);
            set_annot_string_from_array(env, commentAnnot, "T", highlightCommentAuthorsArray, globalCommentIndex);
            set_annot_string_from_array(env, commentAnnot, "Contents", highlightCommentContentsArray, globalCommentIndex);
            set_annot_string_from_array(env, commentAnnot, "CreationDate", highlightCommentCreatedDatesArray, globalCommentIndex);
            set_annot_string_from_array(env, commentAnnot, "M", highlightCommentModifiedDatesArray, globalCommentIndex);

            int parentIndex = highlightCommentParentIndices[static_cast<size_t>(globalCommentIndex)];
            void* parentAnnot = annot;
            if (parentIndex >= 0 && parentIndex < commentIndex) {
                void* candidate = commentAnnots[static_cast<size_t>(parentIndex)];
                if (candidate) parentAnnot = candidate;
            }
            if (set_linked_annot_func && parentAnnot) {
                set_linked_annot_func(commentAnnot, "IRT", parentAnnot);
            }
        }

        if (generate_content_func) generate_content_func(page);
        for (void* commentAnnot : commentAnnots) {
            if (commentAnnot) close_annot_func(commentAnnot);
        }
        close_annot_func(annot);
        close_page_func(page);
    }

    // A source stream can leave a transform active (e.g. Android PdfDocument's
    // y inversion). Isolate it with q/Q before PDFium generates another stream.
    // Reload so PDFium computes the final graphics state from the wrapped page.
    using WrapPage = int (*)(void*, const FsMatrixBridge*, const void*);
    auto wrapPage = reinterpret_cast<WrapPage>(dlsym(pdfium_handle, "FPDFPage_TransFormWithClip"));
    const FsMatrixBridge identity{1, 0, 0, 1, 0, 0};
    std::vector<bool> isolated(pageCount, false);
    for (size_t i = 0; i < rasterPageIndices.size(); i++) {
        if (i >= rasterWidths.size() || i >= rasterHeights.size() || i >= rasterPixelOffsets.size() ||
            (i + 1) * 4 > rasterBounds.size()) {
            hadFailure = true;
            break;
        }

        int pageIndex = rasterPageIndices[i];
        int imageWidth = rasterWidths[i];
        int imageHeight = rasterHeights[i];
        int pixelOffset = rasterPixelOffsets[i];
        long long pixelCount = static_cast<long long>(imageWidth) * static_cast<long long>(imageHeight);
        if (pageIndex < 0 || pageIndex >= pageCount || imageWidth <= 0 || imageHeight <= 0 ||
            pixelOffset < 0 || pixelCount <= 0 ||
            static_cast<long long>(pixelOffset) + pixelCount > static_cast<long long>(rasterPixelsLength)) {
            LOGE("PdfiumExport: Invalid raster image payload index=%zu page=%d size=%dx%d offset=%d pixels=%d",
                 i, pageIndex, imageWidth, imageHeight, pixelOffset, rasterPixelsLength);
            hadFailure = true;
            continue;
        }

        void* page = load_page_func(document, pageIndex);
        if (!page) {
            hadFailure = true;
            continue;
        }

        if (!isolated[pageIndex]) {
            const bool wrapped = wrapPage && wrapPage(page, &identity, nullptr);
            // A blank page may have no Contents entry to wrap.
            if (!wrapped && (!count_objects_func || count_objects_func(page) != 0)) {
                close_page_func(page);
                hadFailure = true;
                continue;
            }
            if (wrapped) {
                close_page_func(page);
                page = load_page_func(document, pageIndex);
                if (!page) {
                    hadFailure = true;
                    continue;
                }
            }
            isolated[pageIndex] = true;
        }

        float pageWidth = get_page_width_bridge(page);
        float pageHeight = get_page_height_bridge(page);
        FS_RECTF_BRIDGE bounds{};
        if (pageWidth <= 0.0f || pageHeight <= 0.0f || !visible_page_bounds(page, bounds)) {
            LOGG("raster.page=%d invalid display size %.2fx%.2f", pageIndex, pageWidth, pageHeight);
            close_page_func(page);
            hadFailure = true;
            continue;
        }
        const int rotationCode = page_rotation_code(page);
        const int rotationDegrees = page_rotation_degrees(page);
        float mediaLeft = 0.f, mediaBottom = 0.f, mediaRight = 0.f, mediaTop = 0.f;
        float cropLeft = 0.f, cropBottom = 0.f, cropRight = 0.f, cropTop = 0.f;
        const int haveMedia = get_page_mediabox_func
                ? get_page_mediabox_func(page, &mediaLeft, &mediaBottom, &mediaRight, &mediaTop) : 0;
        const int haveCrop = get_page_cropbox_func
                ? get_page_cropbox_func(page, &cropLeft, &cropBottom, &cropRight, &cropTop) : 0;
        LOGG(
            "raster.page=%d boxes media=[%.2f %.2f %.2f %.2f](%d) crop=[%.2f %.2f %.2f %.2f](%d) "
            "rotCode=%d rotDeg=%d display=%.2fx%.2f",
            pageIndex,
            mediaLeft, mediaBottom, mediaRight, mediaTop, haveMedia,
            cropLeft, cropBottom, cropRight, cropTop, haveCrop,
            rotationCode, rotationDegrees, pageWidth, pageHeight);

        ImageMatrixBridge matrix{};
        const float boundLeft = rasterBounds[i * 4];
        const float boundTop = rasterBounds[i * 4 + 1];
        const float boundRight = rasterBounds[i * 4 + 2];
        const float boundBottom = rasterBounds[i * 4 + 3];
        if (!display_rect_to_image_matrix(
                boundLeft,
                boundTop,
                boundRight,
                boundBottom,
                pageWidth,
                pageHeight,
                rotationDegrees,
                &matrix)) {
            LOGG(
                "raster.page=%d matrix.fail display=%.2fx%.2f rotCode=%d rotDeg=%d "
                "bounds=l%.4f t%.4f r%.4f b%.4f img=%dx%d",
                pageIndex, pageWidth, pageHeight, rotationCode, rotationDegrees,
                boundLeft, boundTop, boundRight, boundBottom, imageWidth, imageHeight);
            close_page_func(page);
            hadFailure = true;
            continue;
        }
        matrix.e += bounds.left;
        matrix.f += bounds.bottom;
        // Unit-square corners → mediabox: (0,0) bottom-left of image, (0,1) top-left of image.
        const double corner00X = matrix.e;
        const double corner00Y = matrix.f;
        const double corner10X = matrix.e + matrix.a;
        const double corner10Y = matrix.f + matrix.b;
        const double corner01X = matrix.e + matrix.c;
        const double corner01Y = matrix.f + matrix.d;
        const double corner11X = matrix.e + matrix.a + matrix.c;
        const double corner11Y = matrix.f + matrix.b + matrix.d;
        LOGG(
            "raster.page=%d display=%.2fx%.2f rotCode=%d rotDeg=%d "
            "bounds=l%.4f t%.4f r%.4f b%.4f img=%dx%d "
            "matrix=[a=%.3f b=%.3f c=%.3f d=%.3f e=%.3f f=%.3f] "
            "corners 00=(%.2f,%.2f) 10=(%.2f,%.2f) 01=(%.2f,%.2f) 11=(%.2f,%.2f)",
            pageIndex, pageWidth, pageHeight, rotationCode, rotationDegrees,
            boundLeft, boundTop, boundRight, boundBottom, imageWidth, imageHeight,
            matrix.a, matrix.b, matrix.c, matrix.d, matrix.e, matrix.f,
            corner00X, corner00Y, corner10X, corner10Y, corner01X, corner01Y, corner11X, corner11Y);
        float rectWidth = std::fabs(static_cast<float>(matrix.a)) > 0.0f
                ? std::fabs(static_cast<float>(matrix.a))
                : std::fabs(static_cast<float>(matrix.c));
        float rectHeight = std::fabs(static_cast<float>(matrix.d)) > 0.0f
                ? std::fabs(static_cast<float>(matrix.d))
                : std::fabs(static_cast<float>(matrix.b));
        if (rectWidth <= 0.5f || rectHeight <= 0.5f) {
            LOGG("raster.page=%d degenerate matrix size %.3fx%.3f", pageIndex, rectWidth, rectHeight);
            close_page_func(page);
            hadFailure = true;
            continue;
        }

        void* imageObject = new_image_object_func(document);
        if (!imageObject) {
            close_page_func(page);
            hadFailure = true;
            continue;
        }

        // The buffer is already in PDFium's order: Bitmap.getPixels() fills rows top-down
        // and FPDFBitmap_CreateEx treats the first row as the image top (shared
        // sharedPdfRasterImageMatrix documents the same contract, and iOS/Desktop feed the
        // buffer unchanged). Reversing rows here mirrored every overlay vertically, which
        // is the flipped text box text of #589. Keep the buffer as built.
        void* bitmap = bitmap_create_ex_func(
                imageWidth,
                imageHeight,
                kPdfBitmapBgra,
                reinterpret_cast<void*>(rasterPixels + pixelOffset),
                imageWidth * 4
        );
        if (!bitmap) {
            if (destroy_page_object_func) destroy_page_object_func(imageObject);
            close_page_func(page);
            hadFailure = true;
            continue;
        }

        void* pages[] = {page};
        if (!set_image_bitmap_func(pages, 1, imageObject, bitmap)) {
            bitmap_destroy_func(bitmap);
            if (destroy_page_object_func) destroy_page_object_func(imageObject);
            close_page_func(page);
            hadFailure = true;
            continue;
        }

        bool positioned = true;
        const char* positionMode = "SetMatrix";
        if (set_image_matrix_func) {
            positioned = set_image_matrix_func(
                    imageObject, matrix.a, matrix.b, matrix.c, matrix.d, matrix.e, matrix.f) != 0;
            if (!positioned) {
                LOGG("raster.page=%d FPDFImageObj_SetMatrix failed", pageIndex);
            }
        } else {
            positionMode = "Transform";
            transform_page_object_func(
                    imageObject, matrix.a, matrix.b, matrix.c, matrix.d, matrix.e, matrix.f);
            LOGG("raster.page=%d used FPDFPageObj_Transform (SetMatrix unavailable)", pageIndex);
        }
        if (!positioned) {
            bitmap_destroy_func(bitmap);
            if (destroy_page_object_func) destroy_page_object_func(imageObject);
            close_page_func(page);
            hadFailure = true;
            continue;
        }

        if (get_image_matrix_func) {
            double ra = 0, rb = 0, rc = 0, rd = 0, re = 0, rf = 0;
            if (get_image_matrix_func(imageObject, &ra, &rb, &rc, &rd, &re, &rf)) {
                LOGG(
                    "raster.page=%d storedMatrix mode=%s [a=%.3f b=%.3f c=%.3f d=%.3f e=%.3f f=%.3f]",
                    pageIndex, positionMode, ra, rb, rc, rd, re, rf);
            } else {
                LOGG("raster.page=%d GetMatrix failed mode=%s", pageIndex, positionMode);
            }
        } else if (get_page_obj_matrix_func) {
            FsMatrixBridge stored{};
            if (get_page_obj_matrix_func(imageObject, &stored)) {
                LOGG(
                    "raster.page=%d storedMatrix mode=%s PageObj [a=%.3f b=%.3f c=%.3f d=%.3f e=%.3f f=%.3f]",
                    pageIndex, positionMode, stored.a, stored.b, stored.c, stored.d, stored.e, stored.f);
            } else {
                LOGG("raster.page=%d PageObjGetMatrix failed mode=%s", pageIndex, positionMode);
            }
        } else {
            LOGG("raster.page=%d GetMatrix symbol missing mode=%s", pageIndex, positionMode);
        }
        if (get_object_bounds_func) {
            float bl = 0, bb = 0, br = 0, bt = 0;
            if (get_object_bounds_func(imageObject, &bl, &bb, &br, &bt)) {
                LOGG(
                    "raster.page=%d objBounds l=%.2f b=%.2f r=%.2f t=%.2f (mediabox y-up)",
                    pageIndex, bl, bb, br, bt);
            }
        }

        if (!insert_page_object_or_destroy(page, imageObject)) {
            LOGG("raster.page=%d insert object failed", pageIndex);
            bitmap_destroy_func(bitmap);
            close_page_func(page);
            hadFailure = true;
            continue;
        }

        rasterBitmapsToDestroy.push_back(bitmap);
        if (!generate_content_func(page)) {
            LOGG("raster.page=%d FPDFPage_GenerateContent failed", pageIndex);
            hadFailure = true;
        }
        LOGG("raster.page=%d inserted ok mode=%s", pageIndex, positionMode);
        close_page_func(page);
    }

    FILE* output = fopen(dest.c_str(), "wb");
    if (!output) {
        LOGE("PdfiumExport: Failed to open destination PDF.");
        releaseRasterResources();
        close_document_func(document);
        return JNI_FALSE;
    }

    PdfiumFileWriter writer{{1, write_pdf_block}, output};
    int saved = save_as_copy_func(document, &writer.base, kPdfNoIncremental);
    if (fclose(output) != 0) saved = 0;
    close_document_func(document);
    releaseRasterResources();

    // This is the private staging file. Never publish a partially annotated
    // copy or report success to the save/share UI when any page failed.
    if (!saved || hadFailure) {
        LOGE("PdfiumExport: Save result=%d hadFailure=%d", saved, hadFailure ? 1 : 0);
        remove(dest.c_str());
        return JNI_FALSE;
    }

    return JNI_TRUE;
}

extern "C" JNIEXPORT jint JNICALL
Java_io_github_fpqc_doxa_pdf_NativePdfiumBridge_getAnnotCount(JNIEnv *env, jclass clazz, jlong pagePtr) {
    std::lock_guard<std::recursive_mutex> lock(g_pdfium_mutex);
    if (!init_pdfium() || !get_annot_count_func || pagePtr == 0) return 0;
    return get_safe_annot_count(reinterpret_cast<void*>(pagePtr));
}

extern "C" JNIEXPORT jint JNICALL
Java_io_github_fpqc_doxa_pdf_NativePdfiumBridge_getAnnotSubtype(JNIEnv *env, jclass clazz, jlong pagePtr, jint index) {
    std::lock_guard<std::recursive_mutex> lock(g_pdfium_mutex);
    if (!init_pdfium() || !get_annot_subtype_func || pagePtr == 0) return 0;
    ScopedPdfAnnot annot = get_annot_checked(reinterpret_cast<void*>(pagePtr), index);
    return annot.get() ? get_annot_subtype_func(annot.get()) : 0;
}

extern "C" JNIEXPORT jfloatArray JNICALL
Java_io_github_fpqc_doxa_pdf_NativePdfiumBridge_getAnnotRect(JNIEnv *env, jclass clazz, jlong pagePtr, jint index) {
    std::lock_guard<std::recursive_mutex> lock(g_pdfium_mutex);
    if (!init_pdfium() || !get_annot_rect_func || pagePtr == 0) return nullptr;
    ScopedPdfAnnot annot = get_annot_checked(reinterpret_cast<void*>(pagePtr), index);
    if (!annot.get()) return nullptr;

    float rect[4];
    if (!get_annot_rect_func(annot.get(), rect)) return nullptr;

    jfloatArray result = env->NewFloatArray(4);
    env->SetFloatArrayRegion(result, 0, 4, rect);
    return result;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_io_github_fpqc_doxa_pdf_NativePdfiumBridge_performClick(JNIEnv *env, jclass clazz, jlong pagePtr, jdouble x, jdouble y) {
    std::lock_guard<std::recursive_mutex> lock(g_pdfium_mutex);
    if (!init_pdfium() || !get_annot_func || !get_annot_rect_func || !get_annot_subtype_func || pagePtr == 0) return JNI_FALSE;

    void* page = reinterpret_cast<void*>(pagePtr);
    int count = get_safe_annot_count(page);
    int hitSubtype = 0;

    LOGI("PdfLinkDiagnostic: [C++] performClick at x=%f, y=%f (Total annots: %d)", x, y, count);

    for (int i = 0; i < count; i++) {
        ScopedPdfAnnot annot = get_annot_checked(page, i);
        if (!annot.get()) continue;

        float r[4];
        if (get_annot_rect_func(annot.get(), r)) {
            float minX = fminf(r[0], r[2]);
            float maxX = fmaxf(r[0], r[2]);
            float minY = fminf(r[1], r[3]);
            float maxY = fmaxf(r[1], r[3]);

            if (x >= minX && x <= maxX && y >= minY && y <= maxY) {
                hitSubtype = get_annot_subtype_func(annot.get());
                LOGI("PdfLinkDiagnostic: [C++] HIT! Annot Index %d, Subtype %d", i, hitSubtype);
                if (get_annot_flags_func) {
                    int flags = get_annot_flags_func(annot.get());
                    LOGI("PdfLinkDiagnostic: [C++] Flags for hit annot: %d", flags);
                }
                break;
            }
        }
    }

    if (hitSubtype != 0) {
        if (hitSubtype == 19 || hitSubtype == 20) {
            LOGI("PdfInteraction: Button clicked (Subtype %d). Performing Blanket Reveal.", hitSubtype);
            bool anyChanged = false;

            for (int j = 0; j < count; j++) {
                ScopedPdfAnnot target = get_annot_checked(page, j);
                if (!target.get() || !get_annot_flags_func || !set_annot_flags_func) continue;

                int flags = get_annot_flags_func(target.get());

                // We check for: Invisible (1), Hidden (2), or NoView (32)
                if (flags & (1 | 2 | 32)) {
                    LOGD("PdfInteraction: Unhiding element at index %d (Flags were 0x%X)", j, flags);

                    // Clear bits 1, 2, and 6 (1 + 2 + 32 = 35)
                    set_annot_flags_func(target.get(), flags & ~35);
                    anyChanged = true;
                }
            }

            if (anyChanged) {
                return JNI_TRUE;
            }
        }
    }

    return JNI_FALSE;
}

extern "C" JNIEXPORT jstring JNICALL
Java_io_github_fpqc_doxa_pdf_NativePdfiumBridge_getLinkInfoAtPoint(JNIEnv *env, jclass clazz, jlong docPtr, jlong pagePtr, jdouble x, jdouble y) {
    std::lock_guard<std::recursive_mutex> lock(g_pdfium_mutex);
    if (!init_pdfium()) {
        LOGE("PdfLinkDiagnostic: init_pdfium failed.");
        return nullptr;
    }
    if (!get_link_at_point_func) {
        LOGE("PdfLinkDiagnostic: get_link_at_point_func is null.");
        return nullptr;
    }
    if (pagePtr == 0 || docPtr == 0) {
        LOGE("PdfLinkDiagnostic: Missing Pointers -> pagePtr=%ld, docPtr=%ld", (long)pagePtr, (long)docPtr);
        return nullptr;
    }

    void* page = reinterpret_cast<void*>(pagePtr);
    void* wrapperDoc = reinterpret_cast<void*>(docPtr);

    void* doc = wrapperDoc ? *(void**)wrapperDoc : nullptr;

    if (!doc) {
        LOGE("PdfLinkDiagnostic: Dereferenced doc pointer is null!");
        return nullptr;
    }

    LOGI("PdfLinkDiagnostic: Checking native link at x=%f, y=%f", x, y);

    void* link = get_link_at_point_func(page, x, y);
    if (!link) {
        LOGI("PdfLinkDiagnostic: No FPDF_LINK found at point.");
        return nullptr;
    }

    LOGI("PdfLinkDiagnostic: FPDF_LINK found!");

    if (get_link_action_func && get_action_type_func) {
        void* action = get_link_action_func(link);
        if (action) {
            unsigned long type = get_action_type_func(action);
            LOGI("PdfLinkDiagnostic: Action Type = %lu", type);

            if (type == 3 && get_uri_path_func) { // 3 = URI
                unsigned long len = get_uri_path_func(doc, action, nullptr, 0);
                if (len > 0) {
                    std::vector<char> buffer(len);
                    get_uri_path_func(doc, action, buffer.data(), len);
                    std::string uri(buffer.data());
                    LOGI("PdfLinkDiagnostic: Extracted Action URI = %s", uri.c_str());
                    std::string result = "URI:" + uri;
                    return env->NewStringUTF(result.c_str());
                }
            } else if (type == 1 && get_action_dest_func && get_dest_page_index_func) { // 1 = GoTo
                void* dest = get_action_dest_func(doc, action);
                if (dest) {
                    int pageIndex = get_dest_page_index_func(doc, dest);
                    LOGI("PdfLinkDiagnostic: Extracted Action GoTo Page = %d", pageIndex);
                    std::string result = "PAGE:" + std::to_string(pageIndex);
                    return env->NewStringUTF(result.c_str());
                }
            } else if ((type == 2 || type == 4) && get_file_path_func) { // 2 = RemoteGoTo, 4 = Launch
                unsigned long len = get_file_path_func(action, nullptr, 0);
                if (len > 0) {
                    std::vector<char> buffer(len);
                    get_file_path_func(action, buffer.data(), len);
                    std::string path(buffer.data());
                    LOGI("PdfLinkDiagnostic: Extracted File Path = %s", path.c_str());
                    std::string result = "URI:" + path;
                    return env->NewStringUTF(result.c_str());
                }
            }
        }
    }

    if (get_dest_func && get_dest_page_index_func) {
        void* dest = get_dest_func(doc, link);
        if (dest) {
            int pageIndex = get_dest_page_index_func(doc, dest);
            LOGI("PdfLinkDiagnostic: Extracted Direct Dest Page = %d", pageIndex);
            std::string result = "PAGE:" + std::to_string(pageIndex);
            return env->NewStringUTF(result.c_str());
        }
    }

    LOGI("PdfLinkDiagnostic: Link found but payload was empty or unsupported.");
    return nullptr;
}
